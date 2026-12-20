package com.shiwushop.trade.service.impl;

import com.shiwushop.product.vo.stock.OrderDeduction;
import com.shiwushop.marketing.ActivityContentHash;
import com.shiwushop.marketing.MarketingSettings;
import com.shiwushop.marketing.service.MarketingOrderSettlement;
import com.shiwushop.marketing.service.MarketingOrderSettlement.Reservation;
import com.shiwushop.marketing.vo.MarketingOrderSource;
import com.shiwushop.member.dto.RewardLine;

import java.util.stream.Collectors;

import com.shiwushop.user.service.AccountTradeGate;
import com.shiwushop.user.entity.address.Address;
import com.shiwushop.common.privacy.PrivacyCipher;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.entity.product.Sku;
import com.shiwushop.marketing.dto.ShopChoice;
import com.shiwushop.marketing.service.MarketingPricingService;
import com.shiwushop.marketing.vo.QuoteVO;
import com.shiwushop.trade.dto.cart.CheckoutDTO;
import com.shiwushop.trade.dto.cart.DirectCheckoutDTO;
import com.shiwushop.trade.entity.cart.CartItem;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.mapper.cart.CartItemMapper;
import com.shiwushop.trade.mapper.order.CheckoutRequestMapper;
import com.shiwushop.trade.mapper.order.OrderItemMapper;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.service.CheckoutService;
import com.shiwushop.trade.vo.order.CheckoutVO;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import lombok.RequiredArgsConstructor;
import com.shiwushop.user.service.AddressService;
import com.shiwushop.product.service.TradingProductService;
import com.shiwushop.product.service.ProductStockService;
import com.shiwushop.product.vo.stock.ProductSale;
import com.shiwushop.merchant.service.ShopService;
import com.shiwushop.member.service.MemberRewardService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/** 结算、库存扣减与订单创建共用一个事务；购物车维护由 CartServiceImpl 负责。 */
@Service
@RequiredArgsConstructor
public class CheckoutServiceImpl implements CheckoutService {
    /** 下单业务错误附加数据中的原因码字段名。 */
    private static final String REASON = "reason";
    /** 在新交易入口检查账号是否仍允许发起交易。 */
    private final AccountTradeGate accountTradeGate;
    /** 读写买家购物车项目，并按用户归属锁定待修改的记录。 */
    private final CartItemMapper cartItemMapper;
    /** 保存结算请求的幂等状态及它创建的订单。 */
    private final CheckoutRequestMapper checkoutRequestMapper;
    /** 读取订单明细、优惠分摊和会员权益核对所需的数据。 */
    private final OrderItemMapper orderItemMapper;
    /** 读写订单、付款和履约状态，并提供取消与到期任务查询。 */
    private final OrderMapper orderMapper;
    /** 加密和解密业务私密字段。 */
    private final PrivacyCipher privacyCipher;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;
    /** 管理买家本人的加密收货地址和默认地址，并向结算提供地址资料。 */
    private final AddressService addresses;
    /** 交易使用的商品快照、规格和可售性。 */
    private final TradingProductService products;
    /** 库存、流水和销量由商品模块维护，加入下单、取消或退款的现有事务。 */
    private final ProductStockService stock;
    /** 处理店铺的公开读取、管理及归属变更。 */
    private final ShopService shops;
    /** 所有权益写入加入调用方事务。 */
    private final MemberRewardService memberRewards;
    /** 提供营销功能开关。 */
    private final MarketingSettings marketing;
    /** 计算活动草稿及请求内容的摘要，供幂等核对。 */
    private final ActivityContentHash contentHash;
    /** 计算会员价、活动优惠、优惠券及各方承担金额。 */
    private final MarketingPricingService pricing;
    /** 由持有订单锁的调用方在同一事务内调用。 */
    private final MarketingOrderSettlement settlement;

    private String promotionRequest(String quoteHash, List<ShopChoice> choices) {
        if (quoteHash == null && (choices == null || choices.isEmpty()))
            return "";
        if (quoteHash == null || choices != null && choices.stream().anyMatch(c -> "AUTO".equals(c.couponMode())))
            throw new BusinessException(400, "提交优惠选择必须确认报价并指定具体券");
        var sorted = choices == null ? List.of() : choices.stream().sorted(Comparator.comparing(ShopChoice::shopId))
                .toList();
        return "|" + quoteHash + "|" + HexFormat.of().formatHex(contentHash.hash(sorted));
    }

    /** 校验所选购物车项和幂等键，锁定归属条目后在一个事务内创建订单。 */
    @Override
    @Transactional
    public CheckoutVO checkoutSelected(Long userId, CheckoutDTO dto) {
        accountTradeGate.requireCanStartTrade(userId);
        if (new HashSet<>(dto.getCartItemIds()).size() != dto.getCartItemIds().size()) {
            throw new BusinessException(400, "购物车项不能重复");
        }
        String content = "CART|" + dto.getCartItemIds().stream().sorted().toList()
                + "|" + dto.getAddressId() + "|" + dto.getConfirmedTotal().stripTrailingZeros().toPlainString();
        byte[] hash = requestHash(content + promotionRequest(dto.getQuoteHash(), dto.getShopChoices()));
        CheckoutVO existing = completedCheckoutIfPresent(userId, dto.getIdempotencyKey(), hash);
        if (existing != null)
            return existing;
        List<Long> ids = dto.getCartItemIds();
        var preview = cartItemMapper.selectOwned(userId, ids);
        if (preview.size() != ids.size())
            throw new BusinessException(404, "购物车商品不存在");
        var locked = products.lockCheckoutShops(preview.stream().map(CartItem::getSkuId).toList());
        CheckoutStart start = beginCheckout(userId, dto.getIdempotencyKey(), hash);
        if (start.replay())
            return completedCheckout(start.id());
        long requestId = start.id();
        Address address = addresses.forCheckout(userId, dto.getAddressId());

        var selected = cartItemMapper.lockOwned(userId, ids);
        if (selected.size() != ids.size())
            throw new BusinessException(404, "购物车商品不存在");
        // 两次读取均按购物车主键排序。数量以锁定值为准，绑定变化则必须重新确认。
        for (int i = 0; i < selected.size(); i++) {
            if (!selected.get(i).getSkuId().equals(preview.get(i).getSkuId()))
                throw new BusinessException(409, "购物车商品已变化，请重新确认");
        }
        CheckoutVO result = placeOrders(userId, address, selected, dto.getConfirmedTotal(), requestId,
                dto.getQuoteHash(), dto.getShopChoices(), locked);
        if (cartItemMapper.deleteOwned(userId, ids) != ids.size())
            throw new BusinessException(409, "购物车商品已变化，请重新确认");
        return result;
    }

    @Override
    @Transactional
    public CheckoutVO checkoutDirect(Long userId, DirectCheckoutDTO dto) {
        accountTradeGate.requireCanStartTrade(userId);
        if (!"NORMAL".equals(dto.getBusinessType()))
            return checkoutActivity(userId, dto);
        if (dto.getActivitySkuId() != null || dto.getGroupId() != null || dto.getBargainId() != null ||
                dto.getConfirmedPointUnits() != null)
            throw new BusinessException(400, "普通下单不能指定专属活动或积分");
        String content = "DIRECT|" + dto.getSkuId() + "|" + dto.getQuantity()
                + "|" + dto.getAddressId() + "|" + dto.getConfirmedTotal().stripTrailingZeros().toPlainString();
        byte[] hash = requestHash(content + promotionRequest(dto.getQuoteHash(), dto.getShopChoices()));
        CheckoutVO existing = completedCheckoutIfPresent(userId, dto.getIdempotencyKey(), hash);
        if (existing != null)
            return existing;
        var locked = products.lockCheckoutShops(List.of(dto.getSkuId()));
        CheckoutStart start = beginCheckout(userId, dto.getIdempotencyKey(), hash);
        if (start.replay())
            return completedCheckout(start.id());
        long requestId = start.id();
        Address address = addresses.forCheckout(userId, dto.getAddressId());
        CartItem item = new CartItem();
        item.setSkuId(dto.getSkuId());
        item.setQuantity(dto.getQuantity());
        return placeOrders(userId, address, List.of(item), dto.getConfirmedTotal(), requestId, dto.getQuoteHash(),
                dto.getShopChoices(), locked);
    }

    private CheckoutVO checkoutActivity(Long userId, DirectCheckoutDTO dto) {
        if (!marketing.enabled())
            throw new BusinessException(409, "营销结算未启用");
        if (!Set.of("FLASH", "GROUP", "BARGAIN", "POINTS").contains(dto.getBusinessType())
                || dto.getActivitySkuId() == null || dto.getSkuId() == null || dto.getQuantity() == null
                || dto.getGroupId() != null && !"GROUP".equals(dto.getBusinessType())
                || dto.getBargainId() != null && !"BARGAIN".equals(dto.getBusinessType())
                || "BARGAIN".equals(dto.getBusinessType()) && dto.getBargainId() == null
                || dto.getConfirmedPointUnits() != null && !"POINTS".equals(dto.getBusinessType())
                || "POINTS".equals(dto.getBusinessType()) && dto.getConfirmedPointUnits() == null
                || dto.getQuoteHash() != null || dto.getShopChoices() != null && !dto.getShopChoices().isEmpty())
            throw new BusinessException(400, "活动结算参数组合不正确");
        String content = "ACTIVITY|" + dto.getBusinessType() + "|" + dto.getActivitySkuId() + "|"
                + dto.getSkuId() + "|" + dto.getQuantity() + "|" + dto.getGroupId() + "|"
                + dto.getBargainId() + "|" + dto.getAddressId() + "|"
                + dto.getConfirmedTotal().stripTrailingZeros().toPlainString() + "|" + dto.getConfirmedPointUnits();
        byte[] hash = requestHash(content);
        CheckoutVO existing = completedCheckoutIfPresent(userId, dto.getIdempotencyKey(), hash);
        if (existing != null)
            return existing;
        Sku listed = products.findSku(dto.getSkuId());
        if (listed == null)
            throw new BusinessException(404, "SKU不存在");
        Product listedProduct = products.findProduct(listed.getProductId());
        if (listedProduct == null)
            throw new BusinessException(404, "商品不存在");
        Long shopId = listedProduct.getShopId();
        // FLASH 共享读协调转店、停业，买家之间不互斥。
        Long ownerAtOrder = ("FLASH".equals(dto.getBusinessType())
                ? shops.shareById(shopId) : shops.lockById(shopId)).getOwnerUserId();
        CheckoutStart start = beginCheckout(userId, dto.getIdempotencyKey(), hash);
        if (start.replay())
            return completedCheckout(start.id());
        long requestId = start.id();
        // 与支付一致，先取得会员锁，再锁活动计数，避免会员初始化与秒杀互相等待。
        memberRewards.prepareOrder(userId);
        MarketingOrderSource source = settlement.prepareSource(userId, dto.getBusinessType(),
                dto.getActivitySkuId(), dto.getQuantity(), dto.getGroupId(), dto.getBargainId(),
                dto.getIdempotencyKey());
        if (!Objects.equals(shopId, source.shopId()) || !Objects.equals(dto.getSkuId(), source.skuId())
                || !Objects.equals(dto.getActivitySkuId(), source.activitySkuId())
                || dto.getQuantity() != source.quantity() || !dto.getBusinessType().equals(source.businessType()))
            throw new BusinessException(409, "活动来源已变化");
        if (dto.getConfirmedTotal().compareTo(source.cashTotal()) != 0
                || "POINTS".equals(source.businessType()) && dto.getConfirmedPointUnits() != source.pointUnits())
            throw new BusinessException(409, "报价已变化，请重新确认",
                    Map.of(REASON, "QUOTE_CHANGED"), null);
        BigDecimal original = listed.getPrice().multiply(BigDecimal.valueOf(source.quantity()));
        if (source.cashTotal().signum() < 0 || original.compareTo(source.cashTotal()) < 0)
            throw new BusinessException(409, "活动报价无效");
        Address address = addresses.forCheckout(userId, dto.getAddressId());
        LocalDateTime now = LocalDateTime.now(businessClock);
        boolean pointsOrder = "POINTS".equals(source.businessType());
        boolean internallyPaid = pointsOrder || source.cashTotal().signum() == 0;
        LocalDateTime deadline = now.plusMinutes(15).withNano(0);
        if (source.expiresAt() == null || !now.isBefore(source.expiresAt()))
            throw new BusinessException(409, "活动已结束");
        if (source.expiresAt().isBefore(deadline))
            deadline = source.expiresAt().withNano(0);
        if (!internallyPaid && !now.isBefore(deadline))
            throw new BusinessException(409, "活动已结束");
        Order order = new Order();
        order.setUserId(userId);
        order.setShopId(shopId);
        order.setShopOwnerUserIdAtOrder(ownerAtOrder);
        order.setBusinessType(source.businessType());
        order.setSettlementKind(pointsOrder ? "POINTS" : internallyPaid ? "ZERO_CASH" : "CASH");
        order.setFulfillmentState("GROUP".equals(source.businessType()) ? "WAIT_GROUP" : "READY");
        order.setStatus(internallyPaid ? OrderStatus.PAID : OrderStatus.UNPAID);
        order.setTotalAmount(source.cashTotal());
        order.setOriginalAmount(pointsOrder ? BigDecimal.ZERO : original);
        order.setDiscountAmount(pointsOrder ? BigDecimal.ZERO : original.subtract(source.cashTotal()));
        order.setPlatformSubsidyAmount(BigDecimal.ZERO);
        order.setPricingVersion(1);
        if (internallyPaid)
            order.setPaidAt(now);
        else
            order.setPayExpiresAt(deadline);
        snapshotAddress(order, userId, address);
        orderMapper.insert(order);
        // 共享读仅用于现金秒杀，其他活动保留原有锁语义。
        boolean sharedFlash = "FLASH".equals(source.businessType()) && !internallyPaid;
        Product product = sharedFlash
                ? products.requireMarketableProductForShare(shopId, source.productId())
                : products.requireMarketableProductForUpdate(shopId, source.productId());
        Sku sku = sharedFlash ? products.shareSku(source.skuId()) : products.lockSku(source.skuId());
        if (sku == null || !Objects.equals(sku.getProductId(), product.getId())
                || !"ACTIVE".equals(sku.getStatus()))
            throw new BusinessException(409, "SKU已停售");
        if (sku.getPrice().compareTo(listed.getPrice()) != 0)
            throw new BusinessException(409, "商品价格已变化，请重新确认");
        OrderItem item = new OrderItem();
        item.setOrderId(order.getId());
        item.setSkuId(sku.getId());
        item.setProductName(product.getName());
        item.setSkuSpec(String.join(" / ", products.optionNames(sku.getId())));
        item.setQuantity(source.quantity());
        item.setUnitPrice(pointsOrder ? BigDecimal.ZERO
                : source.cashTotal().divide(BigDecimal.valueOf(source.quantity())));
        item.setOriginalUnitPrice(sku.getPrice());
        item.setDiscountAmount(pointsOrder ? BigDecimal.ZERO : order.getDiscountAmount());
        item.setPayableAmount(source.cashTotal());
        item.setItemKind(pointsOrder ? "REDEEM" : "SALE");
        item.setSourceActivityId(source.activityId());
        orderItemMapper.insert(item);
        settlement.reserveActivity(new Reservation(order.getId(), shopId, userId, internallyPaid ? now : deadline),
                item.getId(), source.participationId());
        memberRewards.orderCreated(userId, ownerAtOrder, now,
                List.of(new RewardLine(item.getId(), source.cashTotal(), BigDecimal.ZERO)));
        if (internallyPaid) {
            settlement.confirmPaid(order.getId(), userId);
            if (source.groupId() != null)
                orderMapper.releaseSucceededGroup(source.groupId());
            stock.recordSales(List.of(new ProductSale(product.getId(), source.quantity())));
        }
        addresses.markUsed(userId, address.getId(), now);
        checkoutRequestMapper.linkOrder(requestId, order.getId());
        checkoutRequestMapper.markCompleted(requestId);
        BusinessEventLog.committed("trade", "order_created", "order", order.getId());
        // 付款期限以落库精度为准，首次和重试共用响应读取路径。
        return completedCheckout(requestId);
    }

    /**
     * 锁定并检查各 SKU，按店铺拆单并核对用户确认的总价。
     * 所有店铺订单共用当前事务；任一店铺失败时，订单、库存和购物车改动一起回滚。
     */
    private CheckoutVO placeOrders(Long userId, Address address, List<CartItem> selected,
                                   BigDecimal confirmedTotal, Long requestId, String quoteHash,
                                   List<ShopChoice> choices, TradingProductService.CheckoutShops locked) {
        if (quoteHash != null && !marketing.enabled())
            throw new BusinessException(409, "营销结算未启用");
        String level = memberRewards.prepareOrder(userId);
        Map<Long, List<CheckoutLine>> byShop = checkoutLines(selected, locked);
        BigDecimal total = byShop.values().stream().flatMap(List::stream)
                .map(CheckoutLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<Long, QuoteVO.Shop> prices = Map.of();
        Map<Long, List<MarketingPricingService.Allocation>> discounts = Map.of();
        if (marketing.enabled()) {
            var priced = price(userId, address, level, byShop, choices);
            total = priced.quote().totalAmount();
            if ((quoteHash != null && !quoteHash.equals(priced.quote().quoteHash())) ||
                    total.compareTo(confirmedTotal) != 0)
                throw new BusinessException(409, "报价已变化，请重新确认",
                        Map.of(REASON, "QUOTE_CHANGED", "quote", priced.quote()), null);
            prices = priced.quote().shops().stream().collect(Collectors.toMap(QuoteVO.Shop::shopId, q -> q));
            if (!prices.keySet().equals(byShop.keySet()))
                throw new IllegalStateException("报价与结算店铺不一致");
            discounts = priced.allocations().stream().collect(Collectors.groupingBy(
                    MarketingPricingService.Allocation::shopId));
        } else if (total.compareTo(confirmedTotal) != 0) {
            throw new BusinessException(409, "价格已变化，请重新确认",
                    Map.of(REASON, "PRICE_CHANGED", "latestTotal", total), null);
        }

        List<CheckoutVO.PlacedOrder> orders = new ArrayList<>();
        for (var group : byShop.entrySet()) {
            Long shopId = group.getKey();
            orders.add(placeShopOrder(userId, address, shopId, group.getValue().getFirst().ownerId(), group.getValue(),
                    requestId, prices.get(shopId), level, discounts.getOrDefault(shopId, List.of())));
        }
        addresses.markUsed(userId, address.getId(), LocalDateTime.now(businessClock));
        checkoutRequestMapper.markCompleted(requestId);
        return new CheckoutVO(orders, total, 0);
    }

    private Map<Long, List<CheckoutLine>> checkoutLines(List<CartItem> selected,
                                                        TradingProductService.CheckoutShops locked) {
        Map<Long, Integer> quantities = new TreeMap<>();
        selected.forEach(item -> quantities.put(item.getSkuId(), item.getQuantity()));
        var catalog = products.lockCheckoutProducts(locked, quantities);
        Map<Long, List<CheckoutLine>> byShop = new LinkedHashMap<>();
        for (CartItem item : selected.stream().sorted(Comparator.comparing(CartItem::getSkuId)).toList()) {
            var row = catalog.get(item.getSkuId());
            String reason = row.unavailableReason();
            if (reason != null)
                throw new BusinessException(409, reason,
                        Map.of(REASON, "库存不足".equals(reason) ? "OUT_OF_STOCK" : "UNAVAILABLE",
                                "skuId", item.getSkuId()), null);
            byShop.computeIfAbsent(row.product().getShopId(), ignored -> new ArrayList<>())
                    .add(new CheckoutLine(item, row.sku(), row.product(), row.ownerId(), String.join(" / ", row.optionNames())));
        }
        return byShop;
    }

    private MarketingPricingService.Price price(Long userId, Address address, String level,
                                                 Map<Long, List<CheckoutLine>> byShop, List<ShopChoice> choices) {
        if (level == null)
            throw new BusinessException(409, "营销结算需要启用会员");
        var input = byShop.values().stream().flatMap(List::stream).map(CheckoutLine::pricingLine).toList();
        return pricing.price(userId, level, input, choices == null ? List.of() : choices,
                CheckoutQuoteServiceImpl.addressHash(contentHash, address), true);
    }

    /** 在同一事务内落单、扣库存、预占优惠并登记权益。 */
    private CheckoutVO.PlacedOrder placeShopOrder(Long userId, Address address, Long shopId, Long ownerAtOrder,
                                                  List<CheckoutLine> lines, Long requestId, QuoteVO.Shop quote,
                                                  String level,
                                                  List<MarketingPricingService.Allocation> discounts) {
        BigDecimal shopTotal = lines.stream()
                .map(CheckoutLine::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Order order = new Order();
        order.setUserId(userId);
        order.setShopId(shopId);
        order.setShopOwnerUserIdAtOrder(ownerAtOrder);
        if (quote != null) {
            shopTotal = quote.totalAmount();

            order.setMemberLevelCode(level);
            order.setDiscountAmount(quote.discountAmount());
            order.setPlatformSubsidyAmount(discounts.stream().map(MarketingPricingService.Allocation::platformAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            order.setPricingVersion(1);
        }
        order.setBusinessType("NORMAL");
        boolean zeroCash = shopTotal.signum() == 0;
        order.setSettlementKind(zeroCash ? "ZERO_CASH" : "CASH");
        order.setFulfillmentState("READY");
        order.setTotalAmount(shopTotal);
        order.setOriginalAmount(quote == null ? shopTotal : quote.originalAmount());
        snapshotAddress(order, userId, address);
        order.setStatus(zeroCash ? OrderStatus.PAID : OrderStatus.UNPAID);
        if (zeroCash)
            order.setPaidAt(LocalDateTime.now(businessClock));
        else
            order.setPayExpiresAt(LocalDateTime.now(businessClock).plusMinutes(15).withNano(0));
        orderMapper.insert(order);
        List<OrderItem> items = createOrderItems(order.getId(), lines, quote);
        Map<Long, Long> itemIds = items.stream().collect(Collectors.toMap(OrderItem::getSkuId, OrderItem::getId));
        List<OrderDeduction> deductions = lines.stream().map(line -> line.deduction(itemIds.get(line.sku().getId())))
                .toList();
        stock.deductForOrder(order.getId(), deductions);
        var rewardLines = items.stream().map(item -> new RewardLine(item.getId(), item.getPayableAmount(),
                BigDecimal.ZERO)).toList();
        if (!discounts.isEmpty())
            settlement.reserveDiscounts(new Reservation(order.getId(), shopId, userId,
                    zeroCash ? order.getPaidAt() : order.getPayExpiresAt()), quote.selectedUserCouponId(),
                    itemIds, discounts);
        memberRewards.orderCreated(userId, ownerAtOrder, LocalDateTime.now(businessClock), rewardLines);
        if (zeroCash) {
            settlement.confirmPaid(order.getId(), userId);
            stock.recordSales(items.stream().map(item -> new ProductSale(item.getProductId(), item.getQuantity())).toList());
        }
        checkoutRequestMapper.linkOrder(requestId, order.getId());
        BusinessEventLog.committed("trade", "order_created", "order", order.getId());
        return CheckoutVO.PlacedOrder.from(order);
    }

    private List<OrderItem> createOrderItems(Long orderId, List<CheckoutLine> lines, QuoteVO.Shop quote) {
        var prices = quote == null ? Map.<Long, QuoteVO.Item>of() : quote.items().stream()
                .collect(Collectors.toMap(QuoteVO.Item::skuId, i -> i));
        List<OrderItem> items = new ArrayList<>(lines.size());
        for (CheckoutLine line : lines) {
            var price = quote == null ? null : Objects.requireNonNull(prices.get(line.sku().getId()));
            items.add(line.snapshot(orderId, price));
        }
        if (orderItemMapper.insertSaleItems(items) != items.size())
            throw new BusinessException(409, "订单明细写入不完整");
        // 按订单读取真实主键，不能假定自增值连续或与插入顺序一一对应。
        var stored = orderItemMapper.selectForOrder(orderId);
        if (stored.size() != lines.size())
            throw new BusinessException(409, "订单明细不完整");
        return stored;
    }

    private void snapshotAddress(Order order, Long userId, Address address) {
        // 订单保留独立的收货快照；后续修改或删除地址不应改变历史订单。
        order.setConsigneeCiphertext(privacyCipher.encrypt(userId, "orders:consignee",
                privacyCipher.decrypt(userId, "consignee", address.getKeyVersion(), address.getConsigneeCiphertext())));
        order.setPhoneCiphertext(privacyCipher.encrypt(userId, "orders:phone",
                privacyCipher.decrypt(userId, "phone", address.getKeyVersion(), address.getPhoneCiphertext())));
        order.setProvince(address.getProvince());
        order.setCity(address.getCity());
        order.setDistrict(address.getDistrict());
        order.setDetailCiphertext(privacyCipher.encrypt(userId, "orders:detail",
                privacyCipher.decrypt(userId, "detail", address.getKeyVersion(), address.getDetailCiphertext())));
        order.setShippingKeyVersion(1);
    }

    private record CheckoutStart(long id, boolean replay) {}

    /** 先读已完成请求，保证清空购物车后仍能重放。新请求在锁店铺后再竞争唯一键。 */
    private CheckoutVO completedCheckoutIfPresent(Long userId, String key, byte[] hash) {
        var row = checkoutRequestMapper.selectExisting(userId, key);
        return row == null ? null : completedCheckout(verifyRequest(row, hash, true).id());
    }

    private CheckoutStart beginCheckout(Long userId, String key, byte[] hash) {
        boolean replay = false;
        try {
            checkoutRequestMapper.insertProcessing(userId, key, hash);
        } catch (DuplicateKeyException e) {
            replay = true;
        }
        return verifyRequest(checkoutRequestMapper.selectForUpdate(userId, key), hash, replay);
    }

    private CheckoutStart verifyRequest(CheckoutRequestMapper.Request row, byte[] hash, boolean replay) {
        if (!HexFormat.of().formatHex(hash).equalsIgnoreCase(row.requestHash()))
            throw new BusinessException(409, "幂等键已用于其他结算请求");
        if (replay && !"COMPLETED".equals(row.status()))
            throw new BusinessException(409, "结算正在处理");
        return new CheckoutStart(row.id(), replay);
    }

    private byte[] requestHash(String content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 从已完成的幂等请求关联订单重建响应，重复提交不再扣库存或创建订单。 */
    private CheckoutVO completedCheckout(Long requestId) {
        List<CheckoutVO.PlacedOrder> orders = checkoutRequestMapper.selectOrders(requestId).stream()
                .map(this::placedOrder).toList();
        BigDecimal total = orders.stream().map(CheckoutVO.PlacedOrder::totalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CheckoutVO(orders, total, 0);
    }

    private CheckoutVO.PlacedOrder placedOrder(Order order) {
        String type = order.getBusinessType();
        if ("GROUP".equals(type) || "FLASH".equals(type) || "BARGAIN".equals(type)) {
            var participation = settlement.orderParticipation(order.getId());
            if (participation != null)
                return CheckoutVO.PlacedOrder.from(order, participation.groupId(), participation.participationId(),
                        participation.bargainId());
        }
        return CheckoutVO.PlacedOrder.from(order);
    }

    private record CheckoutLine(CartItem item, Sku sku, Product product, Long ownerId, String spec) {
        BigDecimal amount() {
            return sku.getPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
        }

        OrderItem snapshot(Long orderId, QuoteVO.Item price) {
            OrderItem row = new OrderItem();
            row.setOrderId(orderId);
            row.setSkuId(sku.getId());
            row.setProductName(product.getName());
            row.setSkuSpec(spec);
            row.setQuantity(item.getQuantity());
            row.setOriginalUnitPrice(sku.getPrice());
            row.setUnitPrice(price == null ? sku.getPrice() : price.unitPrice());
            row.setPayableAmount(price == null ? amount() : price.payableAmount());
            row.setDiscountAmount(price == null ? BigDecimal.ZERO : price.discountAmount());
            return row;
        }

        OrderDeduction deduction(Long itemId) {
            return new OrderDeduction(sku.getId(), itemId, item.getQuantity(), sku.getStock() - item.getQuantity());
        }

        MarketingPricingService.Line pricingLine() {
            return new MarketingPricingService.Line(sku.getId(), product.getShopId(), ownerId,
                    item.getQuantity(), sku.getPrice());
        }
    }
}
