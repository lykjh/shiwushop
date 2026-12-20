package com.shiwushop.marketing.service.impl;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.ActivityContentHash;
import com.shiwushop.marketing.PromotionAmounts;
import com.shiwushop.marketing.dto.ShopChoice;
import com.shiwushop.marketing.mapper.MarketingPricingMapper;
import com.shiwushop.marketing.mapper.MarketingPricingMapper.Scope;
import com.shiwushop.marketing.mapper.MarketingPricingMapper.Tier;
import com.shiwushop.marketing.mapper.MarketingPricingMapper.UsedQuota;
import com.shiwushop.marketing.model.MarketingActivity;
import com.shiwushop.marketing.model.MarketingBudget;
import com.shiwushop.marketing.model.PricingScope;
import com.shiwushop.marketing.model.UserCoupon;
import com.shiwushop.marketing.service.MarketingPricingService;
import com.shiwushop.marketing.vo.QuoteVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MarketingPricingServiceImpl implements MarketingPricingService {
    /** 为报价和锁内结算查询活动价、优惠券、预算及已用额度。 */
    private final MarketingPricingMapper mapper;
    /** 计算活动草稿及请求内容的摘要，供幂等核对。 */
    private final ActivityContentHash hash;
    /** 将业务对象与 JSON 相互转换。 */
    private final ObjectMapper json;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;
    /** 报价计算使用的零金额，单位为元，保留两位小数。 */
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    /** 报价原始总金额上限，单位为元，与 DECIMAL(18,2) 的最大值一致。 */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999999.99");

    private static final Comparator<PricingScope> LOWEST_PRICE = Comparator.comparing(PricingScope::getPrice)
            .thenComparingInt(p -> p.getActivityType().equals("MEMBER_PRICE") ? 0 : 1)
            .thenComparing(PricingScope::getActivityId);

    private record Raw(Long activity, String kind, Long coupon, Long tier, BigDecimal amount, String snapshot) {
    }

    private record ItemDiscount(Long sku, Raw benefit) {
    }

    private static class Item {
        /** 计算当前报价项所用的原始结算明细。 */
        final Line line;
        /** unitPrice 表示单件商品的销售金额，单位为元。payable 表示应付金额。 */
        BigDecimal unitPrice, payable;
        /** 活动 SKU ID。 */
        Long activitySku;
        /** 当前报价项已应用的各笔优惠明细。 */
        final List<Raw> discounts = new ArrayList<>();

        Item(Line line) {
            this.line = line;
            this.unitPrice = line.ordinaryPrice();
            this.payable = unitPrice.multiply(BigDecimal.valueOf(line.quantity()));
        }

        BigDecimal original() {
            return line.ordinaryPrice().multiply(BigDecimal.valueOf(line.quantity()));
        }

        QuoteVO.Item view() {
            return new QuoteVO.Item(line.skuId(), line.quantity(), "SALE", line.ordinaryPrice(), unitPrice,
                    unitPrice.multiply(BigDecimal.valueOf(line.quantity())), original().subtract(payable), payable,
                    activitySku,
                    discounts.stream().map(d -> new QuoteVO.Benefit(d.activity(), d.kind(), d.amount())).toList());
        }
    }

    private record Funding(long activity, long shop) {}

    private record Benefits(Map<Long, List<Tier>> tiers, Map<Long, Set<Long>> skus, Map<Funding, Integer> shares,
                            List<UserCoupon> coupons) {
        List<Item> eligible(long activity, List<Item> items) {
            var scope = skus.getOrDefault(activity, Set.of());
            return items.stream().filter(item -> scope.contains(item.line.skuId())).toList();
        }
    }

    private record Purchase(long quantity, int limit) {
        Purchase combine(Purchase other) {
            return new Purchase(quantity + other.quantity, Math.min(limit, other.limit));
        }
    }

    private record Offer(UserCoupon coupon, BigDecimal saving) {
        private static final Comparator<Offer> BEST = Comparator.comparing(Offer::saving).reversed()
                .thenComparing(o -> o.coupon().getExpiresAt()).thenComparing(o -> o.coupon().getId());
    }

    private static void conflict(String reason, String message) {
        throw new BusinessException(409, message, Map.of("reason", reason), null);
    }

    private boolean eligible(String codes, String level) {
        return Arrays.asList(json.readValue(codes, String[].class)).contains(level);
    }

    /** 预览与下单复用同一算法；lock=true 在调用方结算事务内锁定活动、限额及预算。 */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Price price(Long user, String level, List<Line> lines, List<ShopChoice> choices, String addressHash,
                       boolean lock) {
        var now = LocalDateTime.now(businessClock);
        // 固定明细顺序，使余分分配和报价摘要不受客户端提交顺序影响。
        var sorted = lines.stream().sorted(Comparator.comparing(Line::shopId).thenComparing(Line::skuId)).toList();
        var items = sorted.stream().map(Item::new).toList();
        var byShop = items.stream().collect(Collectors.groupingBy(i -> i.line.shopId(), LinkedHashMap::new,
                Collectors.toList()));
        var selections = selections(choices, byShop.keySet());
        var benefits = loadBenefits(user, level, items, choices, now, lock);
        var shopViews = new ArrayList<QuoteVO.Shop>();
        var candidates = new ArrayList<QuoteVO.CouponCandidate>();
        var usedCoupons = new HashSet<Long>();
        var allocations = new ArrayList<Allocation>();
        BigDecimal original = ZERO, payable = ZERO;
        for (var entry : byShop.entrySet()) {
            long shop = entry.getKey();
            var itemsInShop = entry.getValue();
            var choice = selections.getOrDefault(shop, new ShopChoice(shop, "NONE", null, null, null));
            if (choice.reductionActivityId() != null)
                reduce(shop, itemsInShop, choice.reductionActivityId(), benefits);
            Long coupon = applyCoupon(shop, itemsInShop, choice, benefits, candidates, usedCoupons);
            allocate(shop, itemsInShop, benefits.shares(), allocations);

            var shopOriginal = itemsInShop.stream().map(Item::original).reduce(ZERO, BigDecimal::add);
            var shopPayable = subtotal(itemsInShop);
            original = original.add(shopOriginal);
            payable = payable.add(shopPayable);
            shopViews.add(new QuoteVO.Shop(shop, shopOriginal, shopOriginal.subtract(shopPayable), shopPayable, 0,
                    coupon, choice.reductionActivityId(), null, itemsInShop.stream().map(Item::view).toList()));
        }
        if (original.compareTo(MAX_AMOUNT) > 0)
            throw new BusinessException(400, "报价总金额超过金额上限", Map.of("reason", "INVALID_ARGUMENT"), null);
        BigDecimal reward = ZERO;
        boolean ownPurchase = false;
        for (var item : items) {
            if (user.equals(item.line.ownerUserId()))
                ownPurchase = true;
            else
                reward = reward.add(item.payable);
        }
        // 店主与地址也参与摘要，防止转店或修改地址后仍以旧报价确认权益。
        String quoteHash = HexFormat.of()
                .formatHex(hash.hash(Map.of("userId", user, "addressHash", addressHash, "level", level,
                        "shops", shopViews, "owners",
                        sorted.stream().map(Line::ownerUserId).toList(), "businessType", "NORMAL")));
        var quote = new QuoteVO(quoteHash, now.atOffset(ZoneOffset.ofHours(8)), "NORMAL", level, original,
                original.subtract(payable), payable, 0,
                shopViews, candidates, new QuoteVO.RewardPreview(reward.movePointRight(2).longValueExact(), reward,
                ownPurchase ? "SELF_SHOP_OWNER" : null));
        return new Price(quote, allocations);
    }

    private Map<Long, ShopChoice> selections(List<ShopChoice> choices, Set<Long> shops) {
        var selections = new HashMap<Long, ShopChoice>();
        for (var choice : choices) {
            if (!shops.contains(choice.shopId()) || selections.put(choice.shopId(), choice) != null
                    || choice.couponMode().equals("SELECT") != (choice.userCouponId() != null))
                throw new BusinessException(400, "店铺优惠选择重复、无对应商品或券参数不匹配",
                        Map.of("reason", "INVALID_ARGUMENT"), null);
            if (choice.giftActivityId() != null)
                conflict("GIFT_STOCK_NOT_ENOUGH", "满赠库存链路尚未就绪");
        }
        return selections;
    }

    /** 下单先锁价格和商品范围，再锁跨版本限额、所选优惠券及预算。 */
    private Benefits loadBenefits(Long user, String level, List<Item> items, List<ShopChoice> choices,
                                  LocalDateTime now, boolean lock) {
        var selectedCoupons = choices.stream().map(ShopChoice::userCouponId).filter(Objects::nonNull).toList();
        List<UserCoupon> coupons;
        if (lock)
            coupons = selectedCoupons.isEmpty() ? List.of() : mapper.couponMetadata(user, selectedCoupons);
        else
            coupons = mapper.available(user, now, false, null);

        var skus = items.stream().map(i -> i.line.skuId()).toList();
        var prices = mapper.prices(skus, level, now, lock);
        var reductions = choices.stream().map(ShopChoice::reductionActivityId).filter(Objects::nonNull)
                .distinct().sorted().toList();
        checkReductions(reductions, level, now, lock);
        var activities = new TreeSet<>(reductions);
        coupons.forEach(c -> activities.add(c.getActivityId()));
        var scopes = activities.isEmpty() ? Map.<Long, Set<Long>>of()
                : mapper.scopes(List.copyOf(activities), skus, lock).stream().collect(Collectors.groupingBy(
                        Scope::activityId, Collectors.mapping(Scope::skuId, Collectors.toSet())));

        applyPrices(user, level, prices, items, lock);
        if (lock && !selectedCoupons.isEmpty())
            coupons = mapper.available(user, now, true, selectedCoupons);
        prices.forEach(p -> activities.add(p.getActivityId()));
        var shares = activities.isEmpty() ? Map.<Funding, Integer>of() :
                mapper.budgets(List.copyOf(activities), lock).stream().filter(b -> b.shopId() != null)
                        .collect(Collectors.toMap(b -> new Funding(b.activityId(), b.shopId()),
                                MarketingBudget::platformShareBp));
        var tiers = reductions.isEmpty() ? Map.<Long, List<Tier>>of()
                : mapper.tiers(reductions).stream().collect(Collectors.groupingBy(Tier::activityId));
        return new Benefits(tiers, scopes, shares, coupons);
    }

    private void checkReductions(List<Long> ids, String level, LocalDateTime now, boolean lock) {
        if (ids.isEmpty())
            return;
        var byId = mapper.reductions(ids, lock).stream().collect(Collectors.toMap(MarketingActivity::getId, a -> a));
        for (long id : ids) {
            var activity = byId.get(id);
            if (activity == null || !activity.getActivityType().equals("FULL_REDUCTION")
                    || !Set.of("APPROVED", "RUNNING").contains(activity.getStatus()) ||
                    now.isBefore(activity.getStartAt()) || !now.isBefore(activity.getEndAt()))
                conflict("ACTIVITY_NOT_AVAILABLE", "满减活动当前不可用");
            if (!eligible(activity.getEligibleLevelCodes(), level))
                conflict("LEVEL_NOT_ELIGIBLE", "等级不符合满减条件");
        }
    }

    private void applyPrices(Long user, String level, List<PricingScope> prices, List<Item> items, boolean lock) {
        if (prices.isEmpty())
            return;
        var bestBySku = new HashMap<Long, PricingScope>();
        var eligibility = new HashMap<Long, Boolean>();
        for (var price : prices) {
            if (price.getPrice() == null || !eligibility.computeIfAbsent(price.getActivityId(),
                    ignored -> eligible(price.getEligibleLevelCodes(), level)))
                continue;
            bestBySku.merge(price.getSkuId(), price, BinaryOperator.minBy(LOWEST_PRICE));
        }
        var purchases = new TreeMap<String, Purchase>();
        for (var item : items) {
            var best = bestBySku.get(item.line.skuId());
            // 同价保留普通价。活动价相同时会员价优先，再按活动编号决胜。
            if (best == null || best.getPrice().compareTo(item.unitPrice) >= 0)
                continue;
            if (best.getPerUserLimit() != null)
                purchases.merge(best.getActivityCode(), new Purchase(item.line.quantity(), best.getPerUserLimit()),
                        Purchase::combine);
            if (best.getSalesLimit() != null &&
                    (long) best.getReservedQty() + best.getPaidQty() + item.line.quantity() > best.getSalesLimit())
                conflict("PURCHASE_LIMIT_REACHED", "活动销售上限不足");
            item.unitPrice = best.getPrice();
            item.payable = item.unitPrice.multiply(BigDecimal.valueOf(item.line.quantity()));
            item.activitySku = best.getActivitySkuId();
            item.discounts.add(new Raw(best.getActivityId(),
                    best.getActivityType().equals("MEMBER_PRICE") ? "MEMBER" : "LIMITED", null, null,
                    item.original().subtract(item.payable),
                    json.writeValueAsString(Map.of("activitySkuId", item.activitySku,
                            "quantity", item.line.quantity(), "ordinaryUnitPrice", item.line.ordinaryPrice(),
                            "unitPrice", item.unitPrice))));
        }
        if (purchases.isEmpty())
            return;
        var used = mapper.usedQuotas(List.copyOf(purchases.keySet()), user, lock).stream()
                .collect(Collectors.toMap(UsedQuota::activityCode, UsedQuota::used));
        purchases.forEach((code, purchase) -> {
            if (used.getOrDefault(code, 0L) + purchase.quantity() > purchase.limit())
                conflict("PURCHASE_LIMIT_REACHED", "已达到活动累计限购");
        });
    }

    private static BigDecimal subtotal(List<Item> items) {
        return items.stream().map(i -> i.payable).reduce(ZERO, BigDecimal::add);
    }

    private void reduce(long shop, List<Item> items, long id, Benefits benefits) {
        if (!benefits.shares().containsKey(new Funding(id, shop)))
            conflict("ACTIVITY_NOT_AVAILABLE", "满减范围不包含该店铺");
        var eligibleItems = benefits.eligible(id, items);
        var subtotal = subtotal(eligibleItems);
        var tier = benefits.tiers().getOrDefault(id, List.of()).stream()
                .filter(t -> t.thresholdAmount().compareTo(subtotal) <= 0)
                .max(Comparator.comparing(Tier::thresholdAmount)).orElse(null);
        if (tier != null)
            apply(eligibleItems, id, "FULL_REDUCTION", null, tier.id(), tier.reductionAmount().min(subtotal),
                    json.writeValueAsString(Map.of("thresholdAmount", tier.thresholdAmount(),
                            "reductionAmount", tier.reductionAmount())));
    }

    /** 同一张券只在首个选用的店铺生效。同活动多张券复用满减后的可用金额。 */
    private Long applyCoupon(long shop, List<Item> items, ShopChoice choice, Benefits benefits,
                             List<QuoteVO.CouponCandidate> candidates, Set<Long> used) {
        var subtotals = new HashMap<Long, BigDecimal>();
        Offer chosen = null;
        for (var coupon : benefits.coupons()) {
            var activity = coupon.getActivityId();
            if (!benefits.shares().containsKey(new Funding(activity, shop)))
                continue;
            var subtotal = subtotals.computeIfAbsent(activity, id -> subtotal(benefits.eligible(id, items)));
            boolean valid = !used.contains(coupon.getId()) && subtotal.compareTo(coupon.getThresholdAmount()) >= 0;
            var saving = valid ? coupon.getFaceAmount().min(subtotal) : ZERO;
            candidates.add(new QuoteVO.CouponCandidate(coupon.getId(), shop, valid,
                    valid ? null : "COUPON_NOT_USABLE", saving));
            if (!valid || "NONE".equals(choice.couponMode()))
                continue;
            var offer = new Offer(coupon, saving);
            if (coupon.getId().equals(choice.userCouponId()) || "AUTO".equals(choice.couponMode())
                    && (chosen == null || Offer.BEST.compare(offer, chosen) < 0))
                chosen = offer;
        }
        if (chosen == null && "SELECT".equals(choice.couponMode()))
            conflict("COUPON_NOT_USABLE", "指定优惠券当前不可用");
        if (chosen == null)
            return null;
        var coupon = chosen.coupon();
        apply(benefits.eligible(coupon.getActivityId(), items), coupon.getActivityId(), "COUPON", coupon.getId(),
                null, chosen.saving(), json.writeValueAsString(Map.of("faceAmount", coupon.getFaceAmount(),
                        "thresholdAmount", coupon.getThresholdAmount())));
        used.add(coupon.getId());
        return coupon.getId();
    }

    /** 同店同活动先汇总承担额再分回明细，避免逐行取整突破发券时冻结的预算。 */
    private void allocate(long shop, List<Item> items, Map<Funding, Integer> shares, List<Allocation> allocations) {
        var grouped = new LinkedHashMap<Long, List<ItemDiscount>>();
        for (var item : items) {
            for (var discount : item.discounts)
                grouped.computeIfAbsent(discount.activity(), ignored -> new ArrayList<>())
                        .add(new ItemDiscount(item.line.skuId(), discount));
        }
        for (var group : grouped.entrySet()) {
            Integer bp = shares.get(new Funding(group.getKey(), shop));
            if (bp == null)
                conflict("ACTIVITY_NOT_AVAILABLE", "活动预算当前不可用");
            var discounts = group.getValue();
            var amounts = discounts.stream().map(line -> line.benefit().amount()).toList();
            var platform = PromotionAmounts.platformShare(amounts.stream().reduce(ZERO, BigDecimal::add), bp);
            var portions = PromotionAmounts.allocate(platform, amounts);
            for (int i = 0; i < portions.size(); i++) {
                var line = discounts.get(i);
                var discount = line.benefit();
                allocations.add(new Allocation(line.sku(), shop, discount.activity(), discount.kind(), discount.coupon(),
                        discount.tier(), discount.amount(), portions.get(i), bp, discount.snapshot()));
            }
        }
    }

    /** 各层优惠按当时剩余应付分摊，后续满减／用券不会重新使用已扣除的金额。 */
    private void apply(List<Item> items, Long activity, String kind, Long coupon, Long tier, BigDecimal amount,
                       String snapshot) {
        var portions = PromotionAmounts.allocate(amount, items.stream().map(i -> i.payable).toList());
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var portion = portions.get(i);
            if (portion.signum() == 0)
                continue;
            item.payable = item.payable.subtract(portion);
            item.discounts.add(new Raw(activity, kind, coupon, tier, portion, snapshot));
        }
    }
}
