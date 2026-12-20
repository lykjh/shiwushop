package com.shiwushop.marketing.service.impl;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.mapper.*;
import com.shiwushop.marketing.mapper.MarketingOrderSourceMapper.OrderFacts;
import com.shiwushop.marketing.mapper.MarketingOrderSourceMapper.Participation;
import com.shiwushop.marketing.mapper.MarketingOrderSourceMapper.Scope;
import com.shiwushop.marketing.service.MarketingOrderSettlement;
import com.shiwushop.marketing.service.MarketingPricingService.Allocation;
import com.shiwushop.marketing.vo.MarketingOrderSource;
import com.shiwushop.member.service.MemberPointRedemptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class MarketingOrderSettlementImpl implements MarketingOrderSettlement {
    private final MarketingOrderMapper orders;
    private final MarketingOrderSourceMapper sources;
    private final MarketingGroupMapper groups;
    private final MarketingStockMapper stockRows;
    private final MarketingStockLedger stock;
    private final MemberPointRedemptionService points;
    private final MarketingActivityMapper activities;
    private final Clock clock;
    private final MarketingOrderSources activitySources;
    private final DiscountBudgetSettlement discounts;

    @Override
    public MarketingOrderSource prepareSource(Long userId, String businessType, Long activitySkuId,
                                              int quantity, Long groupId, Long bargainId, String requestKey) {
        return activitySources.prepare(userId, businessType, activitySkuId, quantity, groupId, bargainId, requestKey);
    }

    @Override
    public OrderParticipation orderParticipation(long orderId) {
        var association = sources.association(orderId);
        return association == null ? null
                : new OrderParticipation(association.groupId(), association.participationId(), association.bargainId());
    }

    @Override
    public MarketingOrderSource lockSource(Long orderId) {
        return activitySources.lock(orderId);
    }

    @Override
    public void reserveDiscounts(Reservation reservation, Long coupon, Map<Long, Long> items,
                                 List<Allocation> allocations) {
        discounts.reserve(reservation, coupon, items, allocations);
    }

    @Override
    public void reserveActivity(Reservation reservation, long itemId, long participationId) {
        long order = reservation.order();
        long user = reservation.user();
        var pending = activitySources.pending(participationId, user);
        var source = pending.source();
        var facts = sources.orderFacts(order);
        var now = LocalDateTime.now(clock);
        requireMatchingOrder(reservation, itemId, source, facts, now);

        long pointEntry = "POINTS".equals(source.businessType()) ? points.spend(user, order, source.pointUnits()) : 0;
        var current = lockCurrentScope(pending.scope(), reservation.deadline(), now);
        if (sources.bind(participationId, user, order, now) != 1)
            throw conflict("ACTIVITY_ALREADY_ORDERED", "活动参与已转单或到期");
        if (facts.sourceActivityId() == null
                && sources.bindItem(facts.itemId(), order, source.activityId()) != 1)
            throw new IllegalStateException("活动订单项来源绑定失败");
        reserveStock(source, now);
        if (source.groupId() != null && sources.reserveGroupSeat(source.groupId(), now) != 1)
            throw conflict("GROUP_FULL", "团名额已满或已截止");
        if (orders.scopeDelta(source.activitySkuId(), source.quantity(), 0) != 1)
            throw conflict("PURCHASE_LIMIT_REACHED", "活动销售上限不足");
        if (current.perUserLimit() != null) {
            // 活动编码创建后不再修改；读取限购键不需要升级活动行锁。
            var activity = activities.find(source.activityId());
            orders.initializeBuy(source.activitySkuId(), activity.getActivityCode(), user);
            if (orders.quotaDelta(activity.getActivityCode(), user, source.quantity(), 0,
                    current.perUserLimit()) != 1)
                throw conflict("PURCHASE_LIMIT_REACHED", "活动账号限购不足");
        }
        if (pointEntry != 0)
            sources.insertRedemption(order, participationId, source.activitySkuId(), user,
                    source.pointUnits(), pointEntry, pending.participation().requestKey());
    }

    private static void requireMatchingOrder(Reservation reservation, long itemId, MarketingOrderSource source,
                                             OrderFacts facts, LocalDateTime now) {
        if (facts == null || facts.itemCount() != 1 || !facts.userId().equals(reservation.user())
                || !facts.shopId().equals(reservation.shop()) || !source.shopId().equals(reservation.shop())
                || !facts.businessType().equals(source.businessType()) || !facts.skuId().equals(source.skuId())
                || facts.quantity() != source.quantity() || !Objects.equals(itemId, facts.itemId())
                || (facts.sourceActivityId() != null && !facts.sourceActivityId().equals(source.activityId()))
                || !matchesPrice(source, facts) || !source.expiresAt().isAfter(now)
                || (reservation.deadline() != null && reservation.deadline().isAfter(source.expiresAt())))
            throw conflict("ACTIVITY_SOURCE_INVALID", "订单与活动来源或价格不符");
    }

    private static boolean matchesPrice(MarketingOrderSource source, OrderFacts facts) {
        if ("POINTS".equals(source.businessType()))
            return facts.totalAmount().signum() == 0 && facts.payableAmount().signum() == 0;
        var total = facts.unitPrice().multiply(BigDecimal.valueOf(source.quantity()));
        return total.compareTo(source.cashTotal()) == 0 && facts.totalAmount().compareTo(source.cashTotal()) <= 0;
    }

    private Scope lockCurrentScope(Scope scope, LocalDateTime deadline, LocalDateTime now) {
        var current = "FLASH".equals(scope.businessType())
                ? sources.lockFlashScope(scope.activitySkuId()) : sources.lockScope(scope.activitySkuId());
        if (!MarketingOrderSources.available(current, now) || !current.activityId().equals(scope.activityId())
                || (deadline != null && deadline.isAfter(current.endAt())) || !unchangedPrice(scope, current))
            throw conflict("ACTIVITY_NOT_AVAILABLE", "活动商品已不可购买");
        return current;
    }

    private static boolean unchangedPrice(Scope quoted, Scope current) {
        return switch (quoted.businessType()) {
            case "POINTS" -> Objects.equals(current.pointCostUnits(), quoted.pointCostUnits());
            case "BARGAIN" -> true; // 砍价金额来自已锁定的砍价单。
            default -> current.activityPrice() != null && current.activityPrice().compareTo(quoted.activityPrice()) == 0;
        };
    }

    private void reserveStock(MarketingOrderSource source, LocalDateTime now) {
        long participationId = source.participationId();
        if (!"BARGAIN".equals(source.businessType())) {
            stock.reserve(source.activitySkuId(), participationId, source.quantity(),
                    "ACTIVITY:ORDER:" + participationId);
            return;
        }
        var held = stockRows.entry("BARGAIN:START:" + participationId);
        if (held == null || !"RESERVE".equals(held.reason())
                || !held.participationId().equals(participationId))
            throw conflict("ACTIVITY_SOURCE_INVALID", "砍价原库存占用不存在");
        if (sources.orderBargain(source.bargainId(), now) != 1)
            throw conflict("BARGAIN_NOT_QUALIFIED", "砍价资格已变化");
    }

    @Override
    public void confirmPaid(long order, long user) {
        finishActivity(order, user, Outcome.PAID);
        discounts.confirmPaid(order, user);
    }

    @Override
    public void releaseUnpaid(long order, long user) {
        finishActivity(order, user, Outcome.RELEASED);
        discounts.releaseUnpaid(order, user);
    }

    private enum Outcome { PAID, RELEASED }

    private void finishActivity(long order, long user, Outcome outcome) {
        var association = sources.association(order);
        if (association == null) return;
        boolean paid = outcome == Outcome.PAID;
        var participation = sources.participation(association.participationId());
        if (participation == null || !participation.userId().equals(user)
                || !Objects.equals(participation.orderId(), order)
                || !"RESERVED".equals(participation.status()))
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动订单参与状态不符");
        var scope = sources.scope(participation.activitySkuId());
        if (scope == null) throw conflict("ACTIVITY_SOURCE_INVALID", "活动商品来源不存在");
        finishStockAndQuota(participation, scope, paid);
        String status = finishGroupSeat(participation.groupId(), scope, outcome);
        if (sources.finishParticipation(participation.id(), order, status, LocalDateTime.now(clock)) != 1)
            throw new IllegalStateException("活动参与结算失败");
        if (association.bargainId() != null && !paid
                && sources.closeBargainAndReleaseQuota(participation.id()) == 0)
            throw new IllegalStateException("砍价取消与发起额度状态不一致");
        if ("POINTS".equals(scope.businessType())) finishRedemption(order, participation, scope, paid);
    }

    private void finishStockAndQuota(Participation participation, Scope scope, boolean paid) {
        // 与秒杀建单统一按活动 SKU、库存池的顺序加锁。
        if ("FLASH".equals(scope.businessType()) && sources.lockFlashSku(participation.activitySkuId()) == null)
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动商品来源不存在");
        if (paid)
            stock.confirm(participation.activitySkuId(), participation.id(), participation.quantity(),
                    "ACTIVITY:COMMIT:" + participation.id());
        else
            stock.release(participation.activitySkuId(), participation.id(), participation.quantity(),
                    "ACTIVITY:CANCEL:" + participation.id());
        int held = -participation.quantity();
        int consumed = paid ? participation.quantity() : 0;
        if (orders.scopeDelta(participation.activitySkuId(), held, consumed) != 1)
            throw new IllegalStateException("活动销售量结算失败");
        if (scope.perUserLimit() == null) return;
        var activity = activities.find(scope.activityId());
        if (orders.quotaDelta(activity.getActivityCode(), participation.userId(), held, consumed,
                scope.perUserLimit()) != 1)
            throw new IllegalStateException("活动账号额度结算失败");
    }

    private String finishGroupSeat(Long groupId, Scope scope, Outcome outcome) {
        if (groupId == null) return outcome.name();
        var now = LocalDateTime.now(clock);
        var groupDeadline = now.plusSeconds(scope.participationSeconds() == null
                ? 0 : scope.participationSeconds());
        if (groupDeadline.isAfter(scope.endAt())) groupDeadline = scope.endAt();
        int paid = outcome == Outcome.PAID ? 1 : 0;
        if (sources.finishGroupSeat(groupId, paid, now, groupDeadline) == 1) return outcome.name();
        if (outcome == Outcome.RELEASED) throw conflict("GROUP_NOT_READY", "拼团状态已变化");
        var group = sources.group(groupId);
        if (group != null && ("FAILED".equals(group.status())
                || ("FORMING".equals(group.status()) && groups.fail(group.id(), now) == 1)))
            return "REFUND_PENDING";
        throw conflict("GROUP_NOT_READY", "拼团状态已变化");
    }

    private void finishRedemption(long order, Participation participation, Scope scope, boolean paid) {
        if (paid) {
            if (sources.redemptionState(order, "CREATED", "FULFILLING") != 1)
                throw new IllegalStateException("积分兑换状态确认失败");
            return;
        }
        long units = Math.multiplyExact(scope.pointCostUnits(), participation.quantity());
        points.returnSpent(participation.userId(), order, null, units, "CANCEL", false);
        if (sources.returnPoints(order, units) != 1)
            throw new IllegalStateException("积分兑换返还余额不一致");
    }

    /** 按成交快照冲回承担并处理返券；已支付订单的本场限购不恢复。 */
    @Override
    public void refund(long order, long sale) {
        refundActivity(order, sale);
        discounts.refund(order, sale);
    }

    private void refundActivity(long order, long sale) {
        var association = sources.association(order);
        if (association == null) return;
        var participation = sources.participation(association.participationId());
        int quantity = sources.refundQuantity(sale, order);
        if (participation == null || quantity <= 0 || quantity > participation.quantity()
                || !("PAID".equals(participation.status())
                || "REFUND_PENDING".equals(participation.status())))
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动退款来源不符");
        var scope = sources.scope(participation.activitySkuId());
        if ("POINTS".equals(scope.businessType())) {
            long units = Math.multiplyExact(scope.pointCostUnits(), quantity);
            points.returnSpent(participation.userId(), order, sale, units, "AFTERSALE:" + sale, false);
            if (sources.returnPoints(order, units) != 1)
                throw new IllegalStateException("积分兑换退款余额不一致");
        }
        stock.refund(participation.activitySkuId(), participation.id(), quantity,
                "ACTIVITY:REFUND:" + sale + ":" + participation.id());
        if (sources.refundedQuantity(order) >= participation.quantity())
            sources.refundedParticipation(participation.id());
    }

    private static BusinessException conflict(String reason, String message) {
        return new BusinessException(409, message, Map.of("reason", reason), null);
    }
}
