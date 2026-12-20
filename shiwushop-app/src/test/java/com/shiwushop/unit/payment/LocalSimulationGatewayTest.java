package com.shiwushop.unit.payment;

import com.shiwushop.common.BusinessException;
import com.shiwushop.trade.service.impl.LocalSimulationGateway;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.trade.entity.status.PaymentAttemptStatus;
import com.shiwushop.trade.mapper.payment.PaymentAttemptMapper;
import org.junit.jupiter.api.Test;
import com.shiwushop.trade.service.RefundRequestLookup;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import com.shiwushop.payment.service.AlipayGateway;
import java.math.BigDecimal;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LocalSimulationGatewayTest {
    @Test
    void defaultGatewayDoesNotRequireAnEnableFlagOrLocalProfile() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("production");
            context.registerBean(PaymentAttemptMapper.class, () -> mock(PaymentAttemptMapper.class));
            context.registerBean(RefundRequestLookup.class, () -> mock(RefundRequestLookup.class));
            context.register(LocalSimulationGateway.class);
            context.refresh();
            assertEquals("LOCAL_SIMULATION", context.getBean(AlipayGateway.class).channel());
            assertTrue(context.getBean(AlipayGateway.class).configured());
        }
    }

    @Test
    void pendingQueryCannotPayAndSignedCallbackIsNeverAccepted() {
        var payments = mock(PaymentAttemptMapper.class);
        var refunds = mock(RefundRequestLookup.class);
        var gateway = new LocalSimulationGateway(payments, refunds);
        PaymentAttempt payment = new PaymentAttempt();
        payment.setChannel("LOCAL_SIMULATION");
        payment.setAppId("LOCAL_SIMULATION");
        payment.setSellerId("LOCAL_SIMULATION");
        payment.setStatus(PaymentAttemptStatus.PENDING);
        payment.setAmount(new BigDecimal("19.90"));
        when(payments.selectByOutTradeNo("LOCAL_SIMULATION123")).thenReturn(payment);
        assertTrue(gateway.configured());
        assertEquals("WAIT_BUYER_PAY", gateway.query("LOCAL_SIMULATION123").status());
        assertFalse(gateway.verify(Map.of("trade_status", "TRADE_SUCCESS", "sign", "anything")));
        verify(payments).selectByOutTradeNo("LOCAL_SIMULATION123");
        verifyNoMoreInteractions(payments);
        verifyNoInteractions(refunds);
    }

    @Test
    void formalChannelCannotBeQueriedClosedOrRefundedThroughSimulation() {
        var payments = mock(PaymentAttemptMapper.class);
        var refunds = mock(RefundRequestLookup.class);
        var gateway = new LocalSimulationGateway(payments, refunds);
        PaymentAttempt real = new PaymentAttempt();
        real.setChannel("ALIPAY");
        when(payments.selectByOutTradeNo("real")).thenReturn(real);
        assertThrows(BusinessException.class, () -> gateway.query("real"));
        assertThrows(BusinessException.class, () -> gateway.close("real"));
        assertThrows(BusinessException.class, () -> gateway.refund("real", "trade", "refund", BigDecimal.ONE));
        verifyNoInteractions(refunds);
    }

    @Test
    void refundRequiresAMatchingPersistedRequestAndAmount() {
        var payments = mock(PaymentAttemptMapper.class);
        var refunds = mock(RefundRequestLookup.class);
        var gateway = new LocalSimulationGateway(payments, refunds);
        PaymentAttempt payment = new PaymentAttempt();
        payment.setId(71L);
        payment.setChannel(gateway.channel());
        payment.setAppId(gateway.appId());
        payment.setSellerId(gateway.sellerId());
        payment.setStatus(PaymentAttemptStatus.SUCCESS);
        payment.setAlipayTradeNo("trade");
        when(payments.selectByOutTradeNo("order")).thenReturn(payment);
        when(refunds.recoverableAmount(71L, "request")).thenReturn(new BigDecimal("19.90"));

        assertEquals(new BigDecimal("19.90"), gateway.refund("order", "trade", "request", new BigDecimal("19.9")).amount());
        assertThrows(BusinessException.class, () -> gateway.refund("order", "trade", "request", BigDecimal.ONE));
        assertThrows(BusinessException.class, () -> gateway.query("order", "trade", "unknown"));
        assertThrows(BusinessException.class, () -> gateway.query("order", "other", "request"));
    }
}
