package com.shiwushop.unit.commerce.shipment;

import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.shipment.Shipment;
import com.shiwushop.trade.entity.status.*;
import com.shiwushop.trade.mapper.order.*;
import com.shiwushop.trade.mapper.shipment.*;
import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.trade.service.impl.ShipmentServiceImpl;
import com.shiwushop.trade.shipment.*;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.member.service.MemberRewardService;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShipmentSigningTest {
    final Clock clock = Clock.fixed(Instant.parse("2026-11-19T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
    final LocalDateTime now = LocalDateTime.now(clock);
    final ShipmentMapper mapper = mock(ShipmentMapper.class);
    final ShipmentItemMapper items = mock(ShipmentItemMapper.class);
    final OrderMapper orders = mock(OrderMapper.class);
    final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    final ShipmentAuditMapper audit = mock(ShipmentAuditMapper.class);
    final MemberRewardService rewards = mock(MemberRewardService.class);
    final ShipmentServiceImpl service = new ShipmentServiceImpl(mapper, items, orders,
            events, audit, mock(MerchantShopAccess.class), mock(AccountAccess.class), clock, rewards);
    final Shipment shipment = new Shipment();
    final Order order = new Order();

    ShipmentSigningTest() {
        ReflectionTestUtils.setField(service, "simulationEnabled", true);
        order.setId(1L);
        order.setShopId(2L);
        order.setStatus(OrderStatus.PAID);
        order.setFulfillmentState("READY");
        order.setSettlementKind("CASH");
        shipment.setId(8L);
        shipment.setOrderId(1L);
        shipment.setStatus(ShipmentStatus.SHIPPED);
        shipment.setAllocationState("COMPLETE");
        shipment.setShippedAt(now.minusDays(1));
        when(orders.selectForUpdate(1L)).thenReturn(order);
        when(mapper.selectById(8L)).thenReturn(shipment);
        when(mapper.selectByIdForUpdate(8L)).thenReturn(shipment);
        when(items.packageEffectiveQuantity(8L)).thenReturn(1);
    }

    @Test
    void shippingAndTransitDoNotStartCountdown() {
        when(mapper.recordSimulatedTransit(8L, now)).thenReturn(1);
        assertNull(shipment.getAutoConfirmAt());
        service.simulateTracking(3L, 2L, 1L, 8L, ShipmentService.SimulatedTrackingStep.IN_TRANSIT);
        assertNull(shipment.getCarrierSignedAt());
        assertNull(shipment.getAutoConfirmAt());
        assertTrue(service.confirmDue(8L));
        verifyNoInteractions(events, audit, rewards);
        verify(mapper, never()).confirm(any(), any(), any());
    }

    @Test
    void failedSigningWriteCannotStartCountdownOrPublishAnEvent() {
        when(mapper.recordCarrierSigning(8L, now, now.plusDays(3))).thenReturn(0);
        assertThrows(IllegalStateException.class,
                () -> service.simulateTracking(3L, 2L, 1L, 8L, ShipmentService.SimulatedTrackingStep.SIGNED));
        assertNull(shipment.getCarrierSignedAt());
        assertNull(shipment.getAutoConfirmAt());
        verifyNoInteractions(events);
    }

    @Test
    void signingStartsThreeDaysAndRepeatKeepsOriginalDeadline() {
        when(mapper.recordCarrierSigning(8L, now, now.plusDays(3))).thenReturn(1);
        service.simulateTracking(3L, 2L, 1L, 8L, ShipmentService.SimulatedTrackingStep.SIGNED);
        service.simulateTracking(3L, 2L, 1L, 8L, ShipmentService.SimulatedTrackingStep.SIGNED);
        assertEquals(now, shipment.getCarrierSignedAt());
        assertEquals(now.plusDays(3), shipment.getAutoConfirmAt());
        verify(mapper).recordCarrierSigning(8L, now, now.plusDays(3));
        verify(events).publishEvent(new ShipmentSignedEvent(8L, now.plusDays(3)));
        verifyNoMoreInteractions(events);
    }

    @Test
    void oldPersistedTenDayDeadlineIsNotRecalculatedOrConfirmedEarly() {
        shipment.setCarrierSignedAt(now.minusDays(4));
        shipment.setAutoConfirmAt(shipment.getCarrierSignedAt().plusDays(10));
        assertFalse(service.confirmDue(8L));
        verifyNoInteractions(audit, rewards);
        verify(mapper, never()).confirm(any(), any(), any());
    }

    @Test
    void dueMessageAndRepeatedScanConfirmAndAwardOnlyOnce() {
        shipment.setCarrierSignedAt(now.minusDays(3));
        shipment.setAutoConfirmAt(now);
        when(mapper.confirm(8L, ConfirmSource.SYSTEM, now)).thenAnswer(call -> {
            shipment.setStatus(ShipmentStatus.CONFIRMED);
            return 1;
        });
        when(items.requiredQuantity(1L)).thenReturn(1);
        when(items.confirmedEffectiveQuantity(1L)).thenReturn(1);
        when(items.lastEffectiveConfirmation(1L)).thenReturn(now);
        when(orders.markFullyReceived(1L, now)).thenReturn(1);
        var consumer = new ShipmentConfirmConsumer(service);
        consumer.handle("shipment:8");
        consumer.handle("shipment:8");
        assertTrue(service.confirmDue(8L));
        verify(mapper).confirm(8L, ConfirmSource.SYSTEM, now);
        verify(audit).record(null, "SHIPMENT_CONFIRMED_BY_SYSTEM", 8L, "到期自动确认收货", now);
        verify(rewards).receiptConfirmed(1L, now);
        verifyNoMoreInteractions(audit, rewards);
    }

    @Test
    void fullyRefundedPackageIsExcluded() {
        shipment.setCarrierSignedAt(now.minusDays(3));
        shipment.setAutoConfirmAt(now);
        when(items.packageEffectiveQuantity(8L)).thenReturn(0);
        assertTrue(service.confirmDue(8L));
        verify(mapper, never()).confirm(any(), any(), any());
        verifyNoInteractions(audit, rewards);
    }
}
