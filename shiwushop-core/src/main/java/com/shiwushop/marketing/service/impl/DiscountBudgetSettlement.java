package com.shiwushop.marketing.service.impl;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.PromotionAmounts;
import com.shiwushop.marketing.RefundUnits;
import com.shiwushop.marketing.mapper.*;
import com.shiwushop.marketing.mapper.MarketingOrderMapper.OrderBudget;
import com.shiwushop.marketing.mapper.MarketingOrderMapper.RefundShare;
import com.shiwushop.marketing.model.MarketingBudget;
import com.shiwushop.marketing.model.MarketingBudgetHold;
import com.shiwushop.marketing.model.UserCoupon;
import com.shiwushop.marketing.service.MarketingOrderSettlement.Reservation;
import com.shiwushop.marketing.service.MarketingPricingService.Allocation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static java.math.BigDecimal.ZERO;

/** 普通优惠的占用、结算和按原始明细冲回。仅由持有订单事务的结算服务调用。 */
@Component
@RequiredArgsConstructor
public class DiscountBudgetSettlement {
    private final MarketingOrderMapper orders;
    private final MarketingBudgetHoldMapper holds;
    private final MarketingActivityMapper activities;
    private final MarketingCouponMapper coupons;
    private final CouponBudgetCommitments commitments;
    private final Clock clock;
    private final ObjectMapper json;

    private enum Change { RESERVE, COMMIT, RELEASE }

    void reserve(Reservation reservation, Long coupon, Map<Long, Long> items, List<Allocation> discounts) {
        Long version = reserveCoupon(reservation, coupon);
        for (var allocation : discounts) {
            orders.snapshot(items.get(allocation.skuId()), allocation, allocation.userCouponId() == null ? null : version);
        }
        counters(reservation.order(), reservation.user(), Change.RESERVE);

        // 只复用本事务已锁定的行。先锁活动预算，再读取发券时的占用。
        Map<Long, List<MarketingBudget>> budgets = new HashMap<>();
        List<MarketingBudgetHold> parents = null;
        for (var allocation : discounts) {
            var locked = budgets.computeIfAbsent(allocation.activityId(), activities::lockBudgets);
            if (allocation.userCouponId() != null && parents == null) {
                parents = holds.couponHolds(coupon);
            }
            long item = items.get(allocation.skuId());
            for (var budget : locked) {
                reserveShare(reservation, item, allocation, budget, parents);
            }
        }
    }

    private Long reserveCoupon(Reservation reservation, Long coupon) {
        if (coupon == null) return null;
        if (orders.reserveCoupon(coupon, reservation.user(), reservation.order(), reservation.deadline(),
                LocalDateTime.now(clock)) != 1)
            throw conflict("COUPON_NOT_USABLE", "券已过期或被占用");
        return orders.couponVersion(coupon);
    }

    private void reserveShare(Reservation reservation, long item, Allocation allocation,
                              MarketingBudget budget, List<MarketingBudgetHold> parents) {
        if (budget.shopId() != null && budget.shopId() != reservation.shop()) return;
        BigDecimal amount = budget.shopId() == null
                ? allocation.platformAmount() : allocation.amount().subtract(allocation.platformAmount());
        if (amount.signum() == 0) return;

        String key = orderKey(reservation.order(), item, allocation.activityId());
        var hold = new MarketingBudgetHold();
        hold.setBudgetId(budget.id());
        hold.setSourceKind("ORDER");
        hold.setSourceId(reservation.order());
        hold.setOperationKey(key);
        hold.setAuthorizedAmount(amount);
        hold.setHeldAmount(amount);
        hold.setExpiresAt(reservation.deadline());

        boolean transfer = allocation.userCouponId() != null;
        if (transfer) {
            hold.setParentHoldId(transferCouponShare(parents, budget.id(), amount));
        } else if (orders.changeBudget(budget.id(), amount, ZERO) != 1) {
            throw conflict("BUDGET_NOT_ENOUGH", "活动预算不足");
        }
        holds.insert(hold);
        orders.entry(budget.id(), hold.getId(), key, transfer ? "TRANSFER" : "RESERVE",
                transfer ? ZERO : amount, ZERO, reservation.order(), null, LocalDateTime.now(clock));
    }

    private static String orderKey(long order, long item, long activity) {
        return "ORDER:" + order + ":" + item + ":" + activity;
    }

    /** 发券时已预占预算，只转移承担额，下一条明细必须使用转移后的余额。 */
    private long transferCouponShare(List<MarketingBudgetHold> parents, Long budget, BigDecimal amount) {
        for (var parent : parents) {
            if (!parent.getBudgetId().equals(budget) || parent.getHeldAmount().compareTo(amount) < 0) continue;
            if (orders.transfer(parent.getId(), amount) != 1)
                throw new IllegalStateException("券预算承诺余额不一致");
            parent.setHeldAmount(parent.getHeldAmount().subtract(amount));
            return parent.getId();
        }
        throw new IllegalStateException("找不到足额的券预算承诺");
    }

    private void counters(long order, long user, Change change) {
        for (var scope : orders.scopes(order)) {
            int held = change == Change.RESERVE ? scope.quantity() : -scope.quantity();
            int consumed = change == Change.COMMIT ? scope.quantity() : 0;
            if (orders.scopeDelta(scope.id(), held, consumed) != 1)
                throw conflict("PURCHASE_LIMIT_REACHED", "活动销售上限不足");
            if (scope.perUserLimit() == null) continue;
            if (change == Change.RESERVE)
                orders.initializeBuy(scope.id(), scope.code(), user);
            if (orders.quotaDelta(scope.code(), user, held, consumed, scope.perUserLimit()) != 1)
                throw conflict("PURCHASE_LIMIT_REACHED", "活动账号限购不足");
        }
    }

    void confirmPaid(long order, long user) {
        finish(order, user, Change.COMMIT);
    }

    void releaseUnpaid(long order, long user) {
        finish(order, user, Change.RELEASE);
    }

    private void finish(long order, long user, Change change) {
        counters(order, user, change);
        var use = orders.couponUse(order);
        var coupon = use == null ? null : coupons.lockCoupon(use.id());
        boolean expired = coupon != null && !coupon.getExpiresAt().isAfter(LocalDateTime.now(clock));
        boolean paid = change == Change.COMMIT;
        if (use != null) {
            String status = expired ? "EXPIRED" : "AVAILABLE";
            if (orders.finishCoupon(use, order, paid ? "USED" : status, paid ? order : null) != 1)
                throw new IllegalStateException("订单与券占用版本不一致");
        }
        orders.lockOrderBudgets(order);
        for (var hold : orders.holds(order)) {
            if (paid) commitHold(order, hold);
            else releaseHold(order, hold, expired);
        }
        if (expired) commitments.releaseExpired(coupon.getActivityId(), coupon.getId());
    }

    private void commitHold(long order, MarketingBudgetHold hold) {
        var amount = hold.getHeldAmount();
        if (orders.changeBudget(hold.getBudgetId(), amount.negate(), amount) != 1)
            throw new IllegalStateException("订单预算结算失败");
        orders.finishHold(hold.getId(), amount, ZERO, "SPENT");
        orders.entry(hold.getBudgetId(), hold.getId(), "COMMIT:" + hold.getId(), "COMMIT",
                amount.negate(), amount, order, null, LocalDateTime.now(clock));
    }

    private void releaseHold(long order, MarketingBudgetHold hold, boolean expired) {
        var amount = hold.getHeldAmount();
        // 未付取消且券仍有效时保留再次用券所需的预算。
        boolean restore = hold.getParentHoldId() != null && !expired;
        if (restore) {
            orders.restoreParent(hold.getParentHoldId(), amount);
        } else if (orders.changeBudget(hold.getBudgetId(), amount.negate(), ZERO) != 1) {
            throw new IllegalStateException("订单预算结算失败");
        }
        orders.finishHold(hold.getId(), ZERO, amount, "RELEASED");
        orders.entry(hold.getBudgetId(), hold.getId(), "CANCEL:" + hold.getId(), restore ? "TRANSFER" : "RELEASE",
                restore ? ZERO : amount.negate(), ZERO, order, null, LocalDateTime.now(clock));
    }

    void refund(long order, long sale) {
        var now = LocalDateTime.now(clock);
        var use = orders.couponUse(order);
        var coupon = use == null ? null : coupons.lockCoupon(use.id());
        boolean couponValid = coupon != null && coupon.getExpiresAt().isAfter(now);
        var budgets = orders.lockOrderBudgets(order).stream()
                .collect(Collectors.toMap(OrderBudget::id, Function.identity()));
        var byItem = orders.holds(order).stream().collect(Collectors.groupingBy(MarketingBudgetHold::getOperationKey));
        orders.refundedBase(sale, now);
        for (var share : orders.refundShares(sale)) {
            String key = orderKey(order, share.orderItem(), share.activity());
            refundShare(order, sale, share, byItem.getOrDefault(key, List.of()), budgets, couponValid, now);
        }
        if (coupon == null) return;
        // 必须所有 SALE 数量退完，包括零实付明细，不能只看现金退款总额。
        boolean full = orders.fullyReturned(order);
        if (!couponValid)
            commitments.releaseExpired(coupon.getActivityId(), coupon.getId());
        if (!full)
            return;
        if (orders.returnCoupon(use, order, couponValid ? "AVAILABLE" : "EXPIRED") != 1)
            throw new IllegalStateException("返券的订单或版本不一致");
        if (!couponValid)
            return;
        renewCouponHolds(order, sale, coupon, now);
    }

    private void refundShare(long order, long sale, RefundShare share, List<MarketingBudgetHold> itemHolds,
                             Map<Long, OrderBudget> budgets, boolean couponValid, LocalDateTime now) {
        var ranges = json.readValue(share.ranges(), RefundUnits.Range[].class);
        BigDecimal platform = ZERO, merchant = ZERO;
        // 按原商品单位序号计算余分，多次部分退款不能重新平均分配。
        for (var range : ranges) {
            platform = platform.add(PromotionAmounts.units(share.platform(), share.quantity(), range.from(), range.to()));
            merchant = merchant.add(PromotionAmounts.units(share.merchant(), share.quantity(), range.from(), range.to()));
        }
        orders.refundedShare(share, platform, merchant, now);
        for (var hold : itemHolds) {
            var budget = budgets.get(hold.getBudgetId());
            if (budget == null || budget.activityId() != share.activity())
                throw new IllegalStateException("退款预算与订单优惠活动不一致");
            var amount = budget.shopId() == null ? platform : merchant;
            if (amount.signum() == 0) continue;
            refundHold(order, sale, share.saleItem(), hold, amount, couponValid, now);
        }
    }

    private void refundHold(long order, long sale, long saleItem, MarketingBudgetHold hold, BigDecimal amount,
                            boolean couponValid, LocalDateTime now) {
        if (orders.refundHold(hold.getId(), amount) != 1)
            throw new IllegalStateException("退款超过原承担快照");
        boolean restore = hold.getParentHoldId() != null && couponValid;
        var held = restore ? amount : ZERO;
        if (restore) orders.restoreParent(hold.getParentHoldId(), amount);
        if (orders.changeBudget(hold.getBudgetId(), held, amount.negate()) != 1)
            throw new IllegalStateException("退款预算不平");
        orders.entry(hold.getBudgetId(), hold.getId(), "REFUND:" + saleItem + ":" + hold.getId(), "REFUND",
                held, amount.negate(), order, sale, now);
    }

    private void renewCouponHolds(long order, long sale, UserCoupon coupon, LocalDateTime now) {
        // 返券创建新的承诺代次，保留原订单转移链，避免复用已结算的占用记录。
        for (var parent : holds.couponHolds(coupon.getId())) {
            if (parent.getHeldAmount().signum() == 0)
                continue;
            holds.release(parent.getId());
            var next = new MarketingBudgetHold();
            next.setBudgetId(parent.getBudgetId());
            next.setParentHoldId(parent.getId());
            next.setSourceKind("COUPON");
            next.setSourceId(coupon.getId());
            next.setExpiresAt(coupon.getExpiresAt());
            next.setOperationKey("RETURN:" + order + ":" + parent.getId());
            next.setHeldAmount(parent.getHeldAmount());
            next.setAuthorizedAmount(parent.getHeldAmount());
            holds.insert(next);
            orders.entry(next.getBudgetId(), next.getId(), next.getOperationKey(), "TRANSFER", ZERO, ZERO, order, sale,
                    now);
        }
    }

    private static BusinessException conflict(String reason, String message) {
        return new BusinessException(409, message, Map.of("reason", reason), null);
    }
}
