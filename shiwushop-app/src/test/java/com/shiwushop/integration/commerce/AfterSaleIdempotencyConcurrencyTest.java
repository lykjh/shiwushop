package com.shiwushop.integration.commerce;

import com.shiwushop.aftersale.dto.AfterSaleCreateDTO;
import com.shiwushop.aftersale.dto.AfterSaleReviewDTO;
import com.shiwushop.aftersale.service.AfterSaleService;
import com.shiwushop.common.BusinessException;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.payment.service.RefundGateway;
import com.shiwushop.support.CommerceFixture;
import com.shiwushop.support.PaymentHttpFixture;
import com.shiwushop.trade.service.AfterSaleOrderService;
import com.shiwushop.trade.service.impl.LocalSimulationGateway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.autoconfigure.exclude=", "spring.datasource.hikari.maximum-pool-size=2",
        "shop.privacy.key-v1-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
class AfterSaleIdempotencyConcurrencyTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired AfterSaleService service;
    @MockitoBean(name = "localSimulationGateway") LocalSimulationGateway gateway;
    @MockitoSpyBean AfterSaleOrderService orders;
    @MockitoSpyBean MerchantShopAccess access;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void applicationWaitingForOrderLockSeesCommittedReservation(boolean sameKey) throws Exception {
        PaymentHttpFixture.configure(gateway);
        try (var fixture = new CommerceFixture(jdbc, "http://127.0.0.1:" + port)) {
            long order = PaymentHttpFixture.paidOrder(fixture, jdbc);
            var request = request(order);
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            doAnswer(call -> {
                if (Thread.currentThread().getName().equals("late-apply")) {
                    entered.countDown();
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                }
                return call.callRealMethod();
            }).when(orders).lock(order);
            try (var pool = Executors.newSingleThreadExecutor()) {
                var pending = pool.submit(() -> {
                    Thread.currentThread().setName("late-apply");
                    return service.create(fixture.buyer.id(), order, sameKey ? "same-key" : "other-key", request);
                });
                try {
                    assertTrue(entered.await(10, TimeUnit.SECONDS));
                    var first = service.create(fixture.buyer.id(), order, "same-key", request);
                    release.countDown();
                    if (sameKey) {
                        assertEquals(first, pending.get(10, TimeUnit.SECONDS));
                        assertEquals(first, service.create(fixture.buyer.id(), order, "same-key", request));
                        var changed = new AfterSaleCreateDTO("REFUND_ONLY", "另一个原因", request.items());
                        assertEquals(409, assertThrows(BusinessException.class,
                                () -> service.create(fixture.buyer.id(), order, "same-key", changed)).getCode());
                    } else {
                        var failure = assertThrows(ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
                        assertInstanceOf(BusinessException.class, failure.getCause());
                        assertEquals(409, ((BusinessException) failure.getCause()).getCode());
                    }
                    assertEquals(1, jdbc.queryForObject(
                            "SELECT COUNT(*) FROM after_sale_cases WHERE order_id=?", Integer.class, order));
                } finally {
                    release.countDown();
                }
            }
        }
    }

    @Test
    void refundWaitingForShopLockReusesCommittedAttemptWithoutSecondChannelCall() throws Exception {
        PaymentHttpFixture.configure(gateway);
        var channelEntered = new CountDownLatch(1);
        var channelRelease = new CountDownLatch(1);
        doAnswer(call -> {
            channelEntered.countDown();
            assertTrue(channelRelease.await(10, TimeUnit.SECONDS));
            return new RefundGateway.Result(true, call.getArgument(0), call.getArgument(1),
                    call.getArgument(2), call.getArgument(3));
        }).when(gateway).refund(anyString(), anyString(), anyString(), any());
        try (var fixture = new CommerceFixture(jdbc, "http://127.0.0.1:" + port)) {
            long order = PaymentHttpFixture.paidOrder(fixture, jdbc);
            var created = service.create(fixture.buyer.id(), order, "refund-race", request(order));
            long sale = created.id();
            long merchant = fixture.catalog.merchant.id();
            long shop = fixture.catalog.shop;
            service.review(merchant, shop, sale, new AfterSaleReviewDTO(true, null));
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            doAnswer(call -> {
                if (Thread.currentThread().getName().equals("late-refund")) {
                    entered.countDown();
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                }
                return call.callRealMethod();
            }).when(access).requireOwnedForUpdate(eq(merchant), eq(shop), anyString());
            try (var pool = Executors.newFixedThreadPool(2)) {
                try {
                    var pending = pool.submit(() -> {
                        Thread.currentThread().setName("late-refund");
                        return service.refund(merchant, shop, sale);
                    });
                    assertTrue(entered.await(10, TimeUnit.SECONDS));
                    var first = pool.submit(() -> service.refund(merchant, shop, sale));
                    assertTrue(channelEntered.await(10, TimeUnit.SECONDS));
                    release.countDown();
                    var inFlight = pending.get(10, TimeUnit.SECONDS);
                    assertEquals("REFUNDING", inFlight.status());
                    assertEquals("PENDING", inFlight.refund().status());
                    assertEquals(1, jdbc.queryForObject(
                            "SELECT COUNT(*) FROM refund_attempts WHERE case_id=?", Integer.class, sale));
                    assertEquals(19, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?",
                            Integer.class, fixture.sku));
                    channelRelease.countDown();
                    var finished = first.get(10, TimeUnit.SECONDS);
                    assertEquals("REFUNDED", finished.status());
                    assertEquals(inFlight.refund().outRequestNo(), finished.refund().outRequestNo());
                    assertEquals(finished, service.refund(merchant, shop, sale));
                    assertEquals(1, jdbc.queryForObject(
                            "SELECT COUNT(*) FROM refund_attempts WHERE case_id=?", Integer.class, sale));
                    assertEquals(20, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?",
                            Integer.class, fixture.sku));
                    verify(gateway, times(1)).refund(anyString(), anyString(), anyString(), any());
                } finally {
                    release.countDown();
                    channelRelease.countDown();
                }
            }
        } finally {
            channelRelease.countDown();
        }
    }

    private AfterSaleCreateDTO request(long order) {
        Long item = jdbc.queryForObject("SELECT id FROM order_items WHERE order_id=?", Long.class, order);
        return new AfterSaleCreateDTO("REFUND_ONLY", "尺寸不合适",
                List.of(new AfterSaleCreateDTO.Item(item, 1)));
    }
}
