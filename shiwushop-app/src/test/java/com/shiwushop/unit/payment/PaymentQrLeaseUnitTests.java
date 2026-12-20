package com.shiwushop.unit.payment;

import com.shiwushop.payment.service.AlipayGateway;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.entity.status.PaymentAttemptStatus;
import com.shiwushop.trade.mapper.order.OrderItemMapper;
import com.shiwushop.trade.mapper.order.OrderMapper;

import com.shiwushop.trade.mapper.payment.PaymentAttemptMapper;
import com.shiwushop.trade.service.impl.PaymentConfirmation;
import com.shiwushop.trade.service.impl.PaymentQrCheckout;
import com.shiwushop.marketing.service.MarketingOrderSettlement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import com.shiwushop.product.service.ProductStockService;
import com.shiwushop.trade.service.OrderReversalService;

import static org.mockito.Mockito.mock;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentQrLeaseUnitTests {
    @Mock
    OrderMapper orders;
    @Mock
    OrderItemMapper orderItems;
    @Mock
    PaymentAttemptMapper payments;
    @Mock
    AlipayGateway gateway;
    @Mock
    PlatformTransactionManager transactions;
    @Mock
    Clock clock;
    @Mock
    com.shiwushop.member.service.MemberRewardService memberRewards;
    @Mock
    MarketingOrderSettlement promotions;

    @Test
    void commitsClaimBeforeCallingGatewayAndCommitsSavedQrAfterward() {
        PaymentConfirmation confirmation = new PaymentConfirmation(orders, orderItems, payments,
                gateway, mock(ProductStockService.class), transactions, clock, memberRewards, promotions,
                mock(OrderReversalService.class));
        PaymentQrCheckout service = new PaymentQrCheckout(orders, payments, gateway, transactions, clock,
                promotions, confirmation);
        Clock fixed = Clock.fixed(Instant.parse("2026-10-26T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
        when(clock.instant()).thenAnswer(invocation -> fixed.instant());
        when(clock.getZone()).thenReturn(fixed.getZone());
        LocalDateTime now = LocalDateTime.now(fixed);
        Order order = new Order();
        order.setId(10L);
        order.setTotalAmount(new BigDecimal("20.00"));
        order.setStatus(OrderStatus.UNPAID);
        order.setPayExpiresAt(now.plusMinutes(15));
        PaymentAttempt attempt = new PaymentAttempt();
        attempt.setId(20L);
        attempt.setOrderId(order.getId());
        attempt.setChannel("ALIPAY_SANDBOX");
        attempt.setOutTradeNo("SHIWUSHOP-test-20");
        attempt.setAmount(new BigDecimal("20.00"));
        attempt.setAppId("sandbox-app");
        attempt.setSellerId("sandbox-seller");
        attempt.setStatus(PaymentAttemptStatus.PENDING);
        when(payments.selectByOutTradeNo(attempt.getOutTradeNo())).thenReturn(attempt);
        when(orders.selectForUpdate(order.getId())).thenReturn(order);
        when(payments.selectLatestForUpdate(order.getId())).thenReturn(attempt);
        when(gateway.configured()).thenReturn(true);
        when(gateway.channel()).thenReturn("ALIPAY_SANDBOX");
        when(gateway.appId()).thenReturn(attempt.getAppId());
        when(gateway.sellerId()).thenReturn(attempt.getSellerId());
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(payments.claimQrCode(eq(attempt.getId()), any(), any(), any())).thenAnswer(invocation -> {
            attempt.setQrClaimToken(invocation.getArgument(1));
            attempt.setQrClaimExpiresAt(invocation.getArgument(2));
            return 1;
        });
        when(gateway.qrCode(eq(attempt.getOutTradeNo()), eq(attempt.getAmount()), eq(order.getPayExpiresAt())))
                .thenReturn(new AlipayGateway.QrCode("https://qr.alipay.com/unit", now.plusMinutes(14)));
        when(payments.storeQrCode(eq(attempt.getId()), any(), any(), any())).thenReturn(1);

        assertEquals("https://qr.alipay.com/unit", service.checkoutPage(attempt.getOutTradeNo()).qrCode());

        InOrder sequence = inOrder(transactions, gateway, payments);
        sequence.verify(payments).claimQrCode(eq(attempt.getId()), any(), any(), any());
        sequence.verify(transactions).commit(any());
        sequence.verify(gateway)
                .qrCode(eq(attempt.getOutTradeNo()), eq(attempt.getAmount()), eq(order.getPayExpiresAt()));
        sequence.verify(payments).storeQrCode(eq(attempt.getId()), any(), any(), eq(attempt.getQrClaimToken()));
        sequence.verify(transactions).commit(any());
    }
}
