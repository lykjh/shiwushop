package com.shiwushop.unit.marketing;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.ActivityContentHash;
import com.shiwushop.marketing.mapper.*;
import com.shiwushop.marketing.model.MarketingBudget;
import com.shiwushop.marketing.model.MarketingBudgetHold;
import com.shiwushop.marketing.service.MarketingOrderSettlement.Reservation;
import com.shiwushop.marketing.service.MarketingPricingService.Allocation;
import com.shiwushop.marketing.service.impl.*;
import com.shiwushop.member.service.MemberPointRedemptionService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MarketingOrderSettlementTest {
    @Test
    void multiItemCouponTransfersEachShareButLocksBudgetAndParentOnlyOnce() {
        var orders = mock(MarketingOrderMapper.class);
        var holds = mock(MarketingBudgetHoldMapper.class);
        var activities = mock(MarketingActivityMapper.class);
        var settlement = settlement(orders, mock(MarketingOrderSourceMapper.class), mock(MarketingStockLedger.class),
                mock(MarketingGroupMapper.class), holds, activities, Clock.systemDefaultZone());
        var budget = new MarketingBudget(500L, 6L, "PLATFORM", null, BigDecimal.TEN, BigDecimal.TEN,
                BigDecimal.ZERO, 10000, null, 1L);
        var parent = new MarketingBudgetHold();
        parent.setId(700L);
        parent.setBudgetId(500L);
        parent.setHeldAmount(BigDecimal.TEN);
        when(activities.lockBudgets(6L)).thenReturn(List.of(budget));
        when(holds.couponHolds(99L)).thenReturn(List.of(parent));
        when(orders.reserveCoupon(eq(99L), eq(4L), eq(42L), any(), any())).thenReturn(1);
        when(orders.transfer(700L, BigDecimal.ONE)).thenReturn(1);
        doAnswer(call -> {
            MarketingBudgetHold hold = call.getArgument(0);
            hold.setId(hold.getOperationKey().contains(":11:") ? 701L : 702L);
            return null;
        }).when(holds).insert(any());
        var allocations = List.of(
                new Allocation(8L, 3L, 6L, "COUPON", 99L, null, BigDecimal.ONE, BigDecimal.ONE, 10000, "{}"),
                new Allocation(9L, 3L, 6L, "COUPON", 99L, null, BigDecimal.ONE, BigDecimal.ONE, 10000, "{}"));

        settlement.reserveDiscounts(new Reservation(42, 3, 4, LocalDateTime.now().plusMinutes(30)), 99L,
                Map.of(8L, 11L, 9L, 12L), allocations);

        verify(activities).lockBudgets(6L);
        verify(holds).couponHolds(99L);
        verify(orders, times(2)).transfer(700L, BigDecimal.ONE);
        verify(orders, never()).changeBudget(anyLong(), any(), any());
        verify(holds, times(2)).insert(argThat(h -> h.getParentHoldId().equals(700L)));
    }

    @Test
    void partialRefundUsesOriginalUnitRemaindersAndOnlyMatchingOrderItemHolds() {
        var orders = mock(MarketingOrderMapper.class);
        var activities = mock(MarketingActivityMapper.class);
        var settlement = settlement(orders, mock(MarketingOrderSourceMapper.class), mock(MarketingStockLedger.class),
                mock(MarketingGroupMapper.class), mock(MarketingBudgetHoldMapper.class), activities,
                Clock.systemDefaultZone());
        var share = new MarketingOrderMapper.RefundShare(55, 11, 77, 6, 3,
                "[{\"from\":2,\"to\":2,\"cashMinor\":123,\"pointUnits\":0}]",
                new BigDecimal("1.00"), new BigDecimal("2.00"));
        when(orders.lockOrderBudgets(42)).thenReturn(List.of(new MarketingOrderMapper.OrderBudget(500, 6, null),
                new MarketingOrderMapper.OrderBudget(501, 6, 3L)));
        when(orders.holds(42)).thenReturn(List.of(orderHold(700, 500, 11), orderHold(701, 501, 11),
                orderHold(702, 500, 12)));
        when(orders.refundShares(101)).thenReturn(List.of(share));
        when(orders.refundHold(anyLong(), any())).thenReturn(1);
        when(orders.changeBudget(anyLong(), any(), any())).thenReturn(1);

        settlement.refund(42, 101);

        verify(orders).refundedShare(eq(share), eq(new BigDecimal("0.33")), eq(new BigDecimal("0.67")), any());
        verify(orders).refundHold(700L, new BigDecimal("0.33"));
        verify(orders).refundHold(701L, new BigDecimal("0.67"));
        verify(orders, never()).refundHold(eq(702L), any());
        verify(orders).changeBudget(500L, BigDecimal.ZERO, new BigDecimal("-0.33"));
        verify(orders).changeBudget(501L, BigDecimal.ZERO, new BigDecimal("-0.67"));
        verify(orders).lockOrderBudgets(42);
        verify(activities, never()).lockBudgets(anyLong());
        verify(orders, never()).fullyReturned(anyLong());
    }

    private MarketingBudgetHold orderHold(long id, long budget, long item) {
        var hold = new MarketingBudgetHold();
        hold.setId(id);
        hold.setBudgetId(budget);
        hold.setOperationKey("ORDER:42:" + item + ":6");
        return hold;
    }

    @Test
    void flashLocksItsCounterBeforeParticipationForeignKey() {
        var sources = mock(MarketingOrderSourceMapper.class);
        var stock = mock(MarketingStockLedger.class);
        var orders = mock(MarketingOrderMapper.class);
        var settlement = settlement(orders, sources, stock);
        var now = LocalDateTime.now();
        when(sources.scope(7)).thenReturn(new MarketingOrderSourceMapper.Scope(
                6L, 7L, 3L, 5L, 8L, "FLASH", "RUNNING", "SALE", "ON_SALE", "ACTIVE",
                now.minusHours(1), now.plusHours(1), new BigDecimal("10.00"), null, null, null, null, null));
        when(sources.lockFlashSku(7)).thenReturn(7L);
        when(sources.lastId()).thenReturn(9L);
        when(sources.lockParticipation(9)).thenReturn(new MarketingOrderSourceMapper.Participation(
                9L, 7L, 4L, "request", null, null, 1, "RESERVED", now.plusHours(1), null));

        assertEquals(9L, settlement.prepareSource(4L, "FLASH", 7L, 1, null, null, "request").participationId());
        var sequence = inOrder(sources);
        sequence.verify(sources).lockFlashSku(7);
        sequence.verify(sources).insertParticipation(eq(7L), eq(4L), eq("request"), isNull(), eq(1), any(), isNull());
        verify(sources, never()).lockScope(anyLong());
    }

    @Test
    void flashPaymentAndCancellationLockCounterBeforeStockPool() {
        for (boolean paid : new boolean[]{true, false}) {
            var sources = mock(MarketingOrderSourceMapper.class);
            var stock = mock(MarketingStockLedger.class);
            var orders = mock(MarketingOrderMapper.class);
            var settlement = settlement(orders, sources, stock);
            var now = LocalDateTime.now();
            when(sources.association(42)).thenReturn(new MarketingOrderSourceMapper.Association(9L, null, null));
            when(sources.participation(9)).thenReturn(new MarketingOrderSourceMapper.Participation(
                    9L, 7L, 4L, "request", null, 42L, 1, "RESERVED", now.plusHours(1), null));
            when(sources.scope(7)).thenReturn(new MarketingOrderSourceMapper.Scope(
                    6L, 7L, 3L, 5L, 8L, "FLASH", "RUNNING", "SALE", "ON_SALE", "ACTIVE",
                    now.minusHours(1), now.plusHours(1), new BigDecimal("10.00"), null, null, null, null, null));
            when(sources.lockFlashSku(7)).thenReturn(7L);
            when(orders.scopeDelta(7, -1, paid ? 1 : 0)).thenReturn(1);
            when(sources.finishParticipation(eq(9L), eq(42L), anyString(), any())).thenReturn(1);

            if (paid) settlement.confirmPaid(42, 4);
            else settlement.releaseUnpaid(42, 4);
            var sequence = inOrder(sources, stock);
            sequence.verify(sources).lockFlashSku(7);
            if (paid) sequence.verify(stock).confirm(7, 9, 1, "ACTIVITY:COMMIT:9");
            else sequence.verify(stock).release(7, 9, 1, "ACTIVITY:CANCEL:9");
        }
    }

    private MarketingOrderSettlementImpl settlement(MarketingOrderMapper orders,
                                                     MarketingOrderSourceMapper sources, MarketingStockLedger stock) {
        return settlement(orders, sources, stock, mock(MarketingGroupMapper.class), mock(MarketingBudgetHoldMapper.class),
                mock(MarketingActivityMapper.class), Clock.systemDefaultZone());
    }

    private MarketingOrderSettlementImpl settlement(MarketingOrderMapper orders, MarketingOrderSourceMapper sources,
            MarketingStockLedger stock, MarketingGroupMapper groups, MarketingBudgetHoldMapper holds,
            MarketingActivityMapper activities, Clock clock) {
        var source = new MarketingOrderSources(sources, mock(ActivityContentHash.class), clock);
        var discounts = new DiscountBudgetSettlement(orders, holds, activities, mock(MarketingCouponMapper.class),
                mock(CouponBudgetCommitments.class), clock, new ObjectMapper());
        return new MarketingOrderSettlementImpl(orders, sources, groups, mock(MarketingStockMapper.class), stock,
                mock(MemberPointRedemptionService.class), activities, clock, source, discounts);
    }

    @Test
    void paidSeatAfterDeadlineFailsGroupAndKeepsRefundResponsibility() {
        var orders = mock(MarketingOrderMapper.class);
        var sources = mock(MarketingOrderSourceMapper.class);
        var groups = mock(MarketingGroupMapper.class);
        var clock = Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
        var now = LocalDateTime.now(clock);
        var settlement = settlement(orders, sources, mock(MarketingStockLedger.class), groups,
                mock(MarketingBudgetHoldMapper.class), mock(MarketingActivityMapper.class), clock);
        when(sources.association(42)).thenReturn(new MarketingOrderSourceMapper.Association(9L, 10L, null));
        when(sources.participation(9)).thenReturn(new MarketingOrderSourceMapper.Participation(
                9L, 7L, 4L, "request", new byte[32], 42L, 1, "RESERVED", now.plusMinutes(1), 10L));
        when(sources.scope(7)).thenReturn(new MarketingOrderSourceMapper.Scope(
                6L, 7L, 3L, 5L, 8L, "GROUP", "RUNNING", "SALE", "ON_SALE", "ACTIVE",
                now.minusHours(1), now.plusHours(1), new BigDecimal("10.00"), null, 2, 60, null, null));
        when(orders.scopeDelta(7, -1, 1)).thenReturn(1);
        when(sources.group(10)).thenReturn(new MarketingOrderSourceMapper.GroupRoot(
                10L, 7L, 4L, 2, 1, 1, "FORMING", now.minusMinutes(1), now));
        when(groups.fail(10, now)).thenReturn(1);
        when(sources.finishParticipation(eq(9L), eq(42L), eq("REFUND_PENDING"), any())).thenReturn(1);

        assertDoesNotThrow(() -> settlement.confirmPaid(42, 4));
        verify(groups).fail(10, now);
        verify(sources).finishParticipation(eq(9L), eq(42L), eq("REFUND_PENDING"), any());
    }

    @Test
    void changedActivityPriceIsRejectedBeforeBindingOrReserving() {
        var orders = mock(MarketingOrderMapper.class);
        var sources = mock(MarketingOrderSourceMapper.class);
        var stock = mock(MarketingStockLedger.class);
        var settlement = settlement(orders, sources, stock);
        var now = LocalDateTime.now();
        var original = new MarketingOrderSourceMapper.Scope(6L, 7L, 3L, 5L, 8L, "FLASH",
                "RUNNING", "SALE", "ON_SALE", "ACTIVE", now.minusHours(1), now.plusHours(1),
                new BigDecimal("10.00"), null, null, null, null, null);
        var changed = new MarketingOrderSourceMapper.Scope(6L, 7L, 3L, 5L, 8L, "FLASH",
                "RUNNING", "SALE", "ON_SALE", "ACTIVE", now.minusHours(1), now.plusHours(1),
                new BigDecimal("9.00"), null, null, null, null, null);
        when(sources.participation(9)).thenReturn(new MarketingOrderSourceMapper.Participation(
                9L, 7L, 4L, "request", new byte[32], null, 1, "RESERVED", now.plusHours(1), null));
        when(sources.scope(7)).thenReturn(original);
        when(sources.orderFacts(42)).thenReturn(new MarketingOrderSourceMapper.OrderFacts(
                3L, 4L, "FLASH", new BigDecimal("10.00"), 1, 8L, 1,
                new BigDecimal("10.00"), new BigDecimal("10.00"), null, 11L));
        when(sources.lockFlashScope(7)).thenReturn(changed);

        assertEquals(409, assertThrows(BusinessException.class,
                () -> settlement.reserveActivity(new Reservation(42, 3, 4, now.plusMinutes(30)), 11L, 9L)).getCode());
        verify(sources, never()).bind(anyLong(), anyLong(), anyLong(), any());
        verifyNoInteractions(stock);
        verify(sources, never()).lockScope(anyLong());
    }
}
