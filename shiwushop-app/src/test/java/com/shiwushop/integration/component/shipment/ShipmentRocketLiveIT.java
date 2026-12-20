package com.shiwushop.integration.component.shipment;

import com.shiwushop.trade.shipment.*;
import com.shiwushop.trade.dto.shipment.ShipmentCreateDTO;
import com.shiwushop.trade.mapper.shipment.ShipmentMapper;
import com.shiwushop.trade.service.ShipmentService;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationContext;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

// 强制集成入口：无条件跳过；必须显式 -Dtest=ShipmentRocketLiveIT，环境缺失即失败。
@SpringBootTest(properties = {
        "shop.shipment.simulation-enabled=true",
        "shop.shipment.rocket-enabled=true",
        "shop.shipment.rocket-name-server=localhost:29876", "shop.shipment.expiry-enabled=false",
        "shop.shipment.scan-delay-ms=600000", "shop.privacy.key-v1-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
class ShipmentRocketLiveIT {
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ShipmentService shipments;
    @Autowired
    ShipmentMapper shipmentMapper;
    @Autowired
    ShipmentRocketPublisher publisher;
    @Autowired
    ShipmentConfirmConsumer consumer;
    @Autowired
    RocketMQTemplate producer;
    @Autowired
    Clock clock;
    @Autowired
    ApplicationContext context;
    @Autowired
    ShipmentRocketHealthIndicator health;
    private Long merchantId, buyerId, shopId, orderId, categoryId, productId, skuId;

    @BeforeEach
    void isolation() throws Exception {
        try (var connection = jdbc.getDataSource().getConnection()) {
            assertTrue(connection.getMetaData().getURL().startsWith("jdbc:mysql://127.0.0.1:23306/shiwushop_rocket"));
        }
        assertTrue(context.getBeansOfType(ShipmentExpiryJob.class).isEmpty(), "MQ 证明必须关闭扫描");
    }

    @Test
    void threeDaySigningAndEarlyDeliveryGuard() {
        createShipmentFixture();
        var shipment = shipmentMapper.selectByOrderId(orderId);
        assertEquals(shipment.getCarrierSignedAt().plusDays(3), shipment.getAutoConfirmAt());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_type='SHIPMENT' AND aggregate_id=?",
                Integer.class, shipment.getId()));
        assertThrows(IllegalStateException.class, () -> consumer.handle("shipment:" + shipment.getId()));
        assertEquals(0, audits(shipment.getId()));
        makeDue(shipment.getId());
        consumer.handle("shipment:" + shipment.getId());
        consumer.handle("shipment:" + shipment.getId());
        assertEquals(1, audits(shipment.getId()));
    }

    @Test
    void applicationLoggingKeepsFileRollingAndMdc() {
        var logging = (ch.qos.logback.classic.LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory();
        var file = assertInstanceOf(ch.qos.logback.core.rolling.RollingFileAppender.class,
                logging.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).getAppender("FILE"));
        assertTrue(file.getFile().endsWith("shiwushop.log"));
        var encoder = assertInstanceOf(ch.qos.logback.classic.encoder.PatternLayoutEncoder.class, file.getEncoder());
        assertTrue(encoder.getPattern().contains("eventId"));
        var rolling = assertInstanceOf(ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy.class,
                file.getRollingPolicy());
        assertEquals(14, rolling.getMaxHistory());
    }

    @Test
    void healthChecksRealBrokerConsumerRegistration() {
        assertEquals(org.springframework.boot.health.contributor.Status.UP, health.health().getStatus());
    }

    @Test
    void realMessageConfirmsOnlyAfterDeadlineWithScannerAbsent() throws Exception {
        createShipmentFixture();
        var shipment = shipmentMapper.selectByOrderId(orderId);
        LocalDateTime due = LocalDateTime.now(clock).plusSeconds(5).withNano(0);
        jdbc.update("UPDATE shipments SET auto_confirm_at=? WHERE id=?", due, shipment.getId());
        publisher.onSigned(new ShipmentSignedEvent(shipment.getId(), due));
        long timeout = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (audits(shipment.getId()) == 0 && System.nanoTime() < timeout)
            Thread.sleep(100);
        assertEquals(1, audits(shipment.getId()));
        var confirmed = shipmentMapper.selectById(shipment.getId());
        assertEquals("CONFIRMED", confirmed.getStatus().name());
        assertFalse(confirmed.getConfirmedAt().isBefore(due));
        assertEquals("SYSTEM", confirmed.getConfirmSource().name());
        System.out.printf("ROCKET_SAMPLE shipmentId=%d D=%s C=%s lateMs=%d%n", shipment.getId(), due,
                confirmed.getConfirmedAt(), Duration.between(due, confirmed.getConfirmedAt()).toMillis());
    }

    @Test
    void templateRejectsBeyondThreeDaysAndAcceptsThreeDays() {
        for (long delay : new long[]{259205, 864000}) {
            assertThrows(org.springframework.messaging.MessagingException.class, () ->
                    producer.syncSendDeliverTimeMills(ShipmentRocketConfig.TOPIC + ":LIMIT_PROBE", "1",
                            System.currentTimeMillis() + delay * 1000));
        }
        assertEquals(org.apache.rocketmq.client.producer.SendStatus.SEND_OK,
                producer.syncSendDeliverTimeMills(ShipmentRocketConfig.TOPIC + ":LIMIT_PROBE", "1",
                        System.currentTimeMillis() + 259200000L).getSendStatus());
    }

    @Test
    void transactionFailureRollsBackBusinessAndAudit() {
        createShipmentFixture();
        var shipment = shipmentMapper.selectByOrderId(orderId);
        makeDue(shipment.getId());
        var tx = new org.springframework.transaction.support.TransactionTemplate(
                context.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        assertThrows(IllegalStateException.class, () -> tx.executeWithoutResult(status -> {
            consumer.handle("shipment:" + shipment.getId());
            throw new IllegalStateException("injected before commit");
        }));
        assertEquals("SHIPPED", shipmentMapper.selectById(shipment.getId()).getStatus().name());
        assertEquals(0, audits(shipment.getId()));
        consumer.handle("shipment:" + shipment.getId());
        assertEquals(1, audits(shipment.getId()));
    }

    @Test
    void independentScannerCompensatesMissingMessage() {
        createShipmentFixture();
        var shipment = shipmentMapper.selectByOrderId(orderId);
        makeDue(shipment.getId());
        new ShipmentExpiryJob(shipments, shipmentMapper, clock).confirmDue();
        new ShipmentExpiryJob(shipments, shipmentMapper, clock).confirmDue();
        assertEquals("CONFIRMED", shipmentMapper.selectById(shipment.getId()).getStatus().name());
        assertEquals(1, audits(shipment.getId()));
    }

    @Test
    void invalidAndUnknownPayloadsAreHandledSafely() {
        for (String body : new String[]{"bad", "0", "-1", "shipment:9223372036854775808"})
            assertThrows(IllegalArgumentException.class, () -> consumer.handle(body));
        assertDoesNotThrow(() -> consumer.handle("9223372036854775807"));
        assertDoesNotThrow(() -> consumer.handle("shipment:9223372036854775807"));
    }

    private void makeDue(long shipmentId) {
        jdbc.update("UPDATE shipments SET shipped_at=NOW()-INTERVAL 4 DAY, " +
                "carrier_signed_at=NOW()-INTERVAL 3 DAY-INTERVAL 1 SECOND, " +
                "auto_confirm_at=NOW()-INTERVAL 1 SECOND WHERE id=?", shipmentId);
    }

    private int audits(long shipmentId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_events WHERE action='SHIPMENT_CONFIRMED_BY_SYSTEM' AND target_id=?",
                Integer.class, shipmentId);
    }

    private void createShipmentFixture() {
        merchantId = user("merchant");
        buyerId = user("buyer");
        jdbc.update("INSERT INTO user_accounts (user_id,username,password_hash,role,status) " +
                "VALUES (?,?,?,'MERCHANT','ACTIVE')", merchantId, "rocket_" + UUID.randomUUID(), "test-only");
        String shopName = "物流验收店铺-" + UUID.randomUUID();
        jdbc.update("INSERT INTO shops (owner_user_id,name,enabled) VALUES (?,?,1)", merchantId, shopName);
        shopId = jdbc.queryForObject("SELECT id FROM shops WHERE name=?", Long.class, shopName);
        jdbc.update("INSERT INTO orders (user_id,shop_id,total_amount,status,pay_expires_at,paid_at," +
                        "consignee_ciphertext,phone_ciphertext,province,city,district,detail_ciphertext,shipping_key_version) " +
                        "VALUES (?,?,?,'PAID',NOW(),NOW(),?,?,?,?,?,?,1)",
                buyerId, shopId, new BigDecimal("40.00"), new byte[]{1}, new byte[]{1},
                "北京市", "北京市", "海淀区", new byte[]{1});
        orderId = jdbc.queryForObject("SELECT id FROM orders WHERE shop_id=? AND user_id=?", Long.class, shopId,
                buyerId);
        // 多包裹发货按订单明细核算件数，真实链路样本必须有可履约商品。
        String categoryName = "物流验收分类-" + orderId;
        jdbc.update("INSERT INTO categories(name,level,visible,sort_order) VALUES (?,1,1,0)", categoryName);
        categoryId = jdbc.queryForObject("SELECT id FROM categories WHERE name=?", Long.class, categoryName);
        jdbc.update("INSERT INTO products(shop_id,category_id,name,status) VALUES (?,?,'旅行收纳包','ON_SALE')", shopId, categoryId);
        productId = jdbc.queryForObject("SELECT id FROM products WHERE shop_id=?", Long.class, shopId);
        jdbc.update("INSERT INTO skus(product_id,option_signature,price,stock) VALUES (?,'standard',40,1)", productId);
        skuId = jdbc.queryForObject("SELECT id FROM skus WHERE product_id=?", Long.class, productId);
        context.getBean(com.shiwushop.trade.mapper.order.OrderMapper.class)
                .insertCheckoutItem(orderId, skuId, "旅行收纳包", "标准款", 1, new BigDecimal("40.00"));
        var shipment = shipments.ship(merchantId, shopId, orderId, new ShipmentCreateDTO("顺丰", "SF-ROCKET"));
        assertNull(shipment.autoConfirmAt());
        shipments.simulateTracking(merchantId, shopId, orderId, shipment.shipmentId(),
                ShipmentService.SimulatedTrackingStep.SIGNED);
    }

    @AfterEach
    void cleanUp() {
        if (orderId != null) {
            jdbc.update("DELETE FROM audit_events WHERE target_type='SHIPMENT' AND target_id IN " +
                    "(SELECT id FROM shipments WHERE order_id=?)", orderId);
            jdbc.update("DELETE FROM shipment_items WHERE shipment_id IN (SELECT id FROM shipments WHERE order_id=?)", orderId);
            jdbc.update("DELETE FROM shipments WHERE order_id=?", orderId);
            jdbc.update("DELETE FROM order_items WHERE order_id=?", orderId);
            jdbc.update("DELETE FROM orders WHERE id=?", orderId);
        }
        if (skuId != null) jdbc.update("DELETE FROM skus WHERE id=?", skuId);
        if (productId != null) jdbc.update("DELETE FROM products WHERE id=?", productId);
        if (categoryId != null) jdbc.update("DELETE FROM categories WHERE id=?", categoryId);
        if (shopId != null)
            jdbc.update("DELETE FROM shops WHERE id=?", shopId);
        if (merchantId != null)
            jdbc.update("DELETE FROM user_accounts WHERE user_id=?", merchantId);
        if (merchantId != null)
            jdbc.update("DELETE FROM users WHERE id=?", merchantId);
        if (buyerId != null)
            jdbc.update("DELETE FROM users WHERE id=?", buyerId);
    }

    private Long user(String kind) {
        String name = "rocket_" + kind + "_" + UUID.randomUUID();
        jdbc.update("INSERT INTO users (nickname) VALUES (?)", name);
        return jdbc.queryForObject("SELECT id FROM users WHERE nickname=?", Long.class, name);
    }
}

