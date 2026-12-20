package com.shiwushop.integration.component.shipment;

import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.trade.dto.shipment.ShipmentCreateDTO;
import com.shiwushop.trade.dto.shipment.ShipmentPackageCreateDTO;
import com.shiwushop.trade.vo.shipment.ShipmentVO;
import com.shiwushop.common.BusinessException;
import com.shiwushop.trade.entity.shipment.Shipment;
import com.shiwushop.trade.entity.status.ShipmentStatus;
import com.shiwushop.trade.mapper.shipment.ShipmentMapper;
import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.trade.shipment.ShipmentConfirmConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest
class ShipmentConcurrencyTests {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ShipmentService service;
    @Autowired
    private ShipmentMapper shipments;
    @MockitoSpyBean
    private MerchantShopAccess access;
    private final List<Long> orderIds = new ArrayList<>();
    private final List<Long> shopIds = new ArrayList<>();
    private final List<Long> categoryIds = new ArrayList<>();
    private final List<Long> userIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long orderId : orderIds) {
            jdbc.update("DELETE FROM audit_events WHERE target_type='SHIPMENT' AND target_id IN " +
                    "(SELECT id FROM shipments WHERE order_id=?)", orderId);
            jdbc.update("DELETE FROM outbox_events WHERE aggregate_type='SHIPMENT' AND aggregate_id IN " +
                    "(SELECT id FROM shipments WHERE order_id=?)", orderId);
            jdbc.update("DELETE si FROM shipment_items si JOIN shipments s ON s.id=si.shipment_id " +
                    "WHERE s.order_id=?", orderId);
            jdbc.update("DELETE FROM shipments WHERE order_id=?", orderId);
            jdbc.update("DELETE FROM after_sale_cases WHERE order_id=?", orderId);
            jdbc.update("DELETE FROM order_items WHERE order_id=?", orderId);
            jdbc.update("DELETE FROM orders WHERE id=?", orderId);
        }
        for (Long shopId : shopIds) {
            jdbc.update("DELETE s FROM skus s JOIN products p ON p.id=s.product_id WHERE p.shop_id=?", shopId);
            jdbc.update("DELETE FROM products WHERE shop_id=?", shopId);
            jdbc.update("DELETE FROM shops WHERE id=?", shopId);
        }
        for (Long categoryId : categoryIds)
            jdbc.update("DELETE FROM categories WHERE id=?", categoryId);
        for (Long userId : userIds) {
            jdbc.update("DELETE FROM user_accounts WHERE user_id=?", userId);
            jdbc.update("DELETE FROM users WHERE id=?", userId);
        }
    }

    @Test
    void saleRequestedBeforeOrderLockStopsPendingPackage() throws Exception {
        Fixture f = fixture();
        long item = jdbc.queryForObject("SELECT id FROM order_items WHERE order_id=?", Long.class, f.orderId());
        var request = new ShipmentPackageCreateDTO("parcel", "顺丰", "SF" + f.orderId(),
                List.of(new ShipmentPackageCreateDTO.Item(item, 1)));
        var authorized = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        doAnswer(call -> {
            Object shop = call.callRealMethod();
            authorized.countDown();
            assertTrue(proceed.await(10, TimeUnit.SECONDS));
            return shop;
        }).when(access).requireRoleForUpdate(eq(f.merchant()), eq(f.shopId()), eq("FULFILLMENT"), anyString());

        try (var pool = Executors.newSingleThreadExecutor()) {
            var result = pool.submit(() -> {
                try {
                    service.shipPackage(f.merchant(), f.shopId(), f.orderId(), request);
                    return 200;
                } catch (BusinessException conflict) {
                    return conflict.getCode();
                }
            });
            try {
                assertTrue(authorized.await(10, TimeUnit.SECONDS));
                jdbc.update("""
                        INSERT INTO after_sale_cases(order_id,type,status,reason,refund_amount,requested_at)
                        VALUES (?,'REFUND_ONLY','REQUESTED','取消发货',40,NOW())
                        """, f.orderId());
            } finally {
                proceed.countDown();
            }
            assertEquals(409, result.get(10, TimeUnit.SECONDS));
            assertEquals(0, shipments.countByOrderId(f.orderId()));
        }
    }

    @Test
    void concurrentShipmentsCreateOneRecordWithoutSchedulingReceipt() throws Exception {
        Fixture fixture = fixture();
        ShipmentCreateDTO request = new ShipmentCreateDTO("顺丰", "SF123");
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<ShipmentVO> first = pool.submit(() -> {
                start.await();
                return service.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(), request);
            });
            Future<ShipmentVO> second = pool.submit(() -> {
                start.await();
                return service.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(), request);
            });
            start.countDown();
            assertEquals("SHIPPED", first.get().status());
            assertEquals("SHIPPED", second.get().status());
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM shipments WHERE order_id=?",
                Integer.class, fixture.orderId()));
        Shipment shipment = shipments.selectByOrderId(fixture.orderId());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_type='SHIPMENT' AND aggregate_id=?",
                Integer.class, shipment.getId()));
    }

    @Test
    void expiryScanAndRedeliveredMessageConfirmTheParcelOnlyOnce() throws Exception {
        Fixture fixture = fixture();
        service.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(), new ShipmentCreateDTO("顺丰", "SF123"));
        Long id = shipments.selectByOrderId(fixture.orderId()).getId();
        var due = LocalDateTime.now().minusSeconds(5).withNano(0);
        jdbc.update("UPDATE shipments SET shipped_at=?, carrier_signed_at=?, auto_confirm_at=? WHERE id=?",
                due.minusDays(4), due.minusDays(3), due, id);
        var consumer = new ShipmentConfirmConsumer(service);
        assertTrue(service.dueShipmentIds().contains(id));
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            var scan = pool.submit(() -> {
                start.await();
                return service.confirmDue(id);
            });
            var message = pool.submit(() -> {
                start.await();
                consumer.handle("shipment:" + id);
                return null;
            });
            start.countDown();
            assertTrue(scan.get(10, TimeUnit.SECONDS));
            message.get(10, TimeUnit.SECONDS);
        }
        consumer.handle("shipment:" + id);
        assertEquals(ShipmentStatus.CONFIRMED, shipments.selectById(id).getStatus());
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM audit_events WHERE target_type='SHIPMENT'
                  AND action='SHIPMENT_CONFIRMED_BY_SYSTEM' AND target_id=?
                """, Integer.class, id));
    }

    @Test
    void buyerAndSystemConfirmationCannotOverwriteEachOther() throws Exception {
        Fixture fixture = fixture();
        service.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(),
                new ShipmentCreateDTO("顺丰", "SF123"));
        Shipment shipment = shipments.selectByOrderId(fixture.orderId());
        var due = LocalDateTime.now().minusSeconds(1);
        jdbc.update("UPDATE shipments SET shipped_at=?, carrier_signed_at=?, auto_confirm_at=? WHERE id=?",
                due.minusDays(4), due.minusDays(3), due, shipment.getId());

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<?> buyer = pool.submit(() -> {
                start.await();
                return service.confirmByBuyer(fixture.buyer(), fixture.orderId());
            });
            Future<?> system = pool.submit(() -> {
                start.await();
                service.confirmDue(shipment.getId());
                return null;
            });
            start.countDown();
            buyer.get();
            system.get();
        }
        Shipment confirmed = shipments.selectByOrderId(fixture.orderId());
        assertEquals(ShipmentStatus.CONFIRMED, confirmed.getStatus());
        assertNotNull(confirmed.getConfirmedAt());
        assertTrue("BUYER".equals(confirmed.getConfirmSource().name())
                || "SYSTEM".equals(confirmed.getConfirmSource().name()));
        assertEquals(confirmed.getConfirmSource().name(),
                service.confirmByBuyer(fixture.buyer(), fixture.orderId()).confirmSource());
    }

    @Test
    void concurrentDifferentTrackingNumbersRejectTheSecondWrite() throws Exception {
        Fixture fixture = fixture();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<String> first = pool.submit(() -> shipResult(start, fixture, "SF123"));
            Future<String> second = pool.submit(() -> shipResult(start, fixture, "OTHER"));
            start.countDown();
            List<String> results = List.of(first.get(), second.get());
            assertTrue(results.contains("SHIPPED"));
            assertTrue(results.contains("409"));
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM shipments WHERE order_id=?",
                Integer.class, fixture.orderId()));
    }

    private String shipResult(CountDownLatch start, Fixture fixture, String trackingNo) throws InterruptedException {
        start.await();
        try {
            return service.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(),
                    new ShipmentCreateDTO("顺丰", trackingNo)).status();
        } catch (BusinessException conflict) {
            return Integer.toString(conflict.getCode());
        }
    }

    private Fixture fixture() {
        Long merchant = user("MERCHANT");
        Long buyer = user("USER");
        String shopName = "并发物流-" + UUID.randomUUID();
        jdbc.update("INSERT INTO shops (owner_user_id,name,enabled) VALUES (?,?,1)", merchant, shopName);
        Long shopId = jdbc.queryForObject("SELECT id FROM shops WHERE name=?", Long.class, shopName);
        shopIds.add(shopId);
        String categoryName = "并发物流分类-" + UUID.randomUUID();
        jdbc.update("INSERT INTO categories(name,level,visible,sort_order) VALUES (?,1,1,0)", categoryName);
        Long category = jdbc.queryForObject("SELECT id FROM categories WHERE name=?", Long.class, categoryName);
        categoryIds.add(category);
        String productName = "并发物流商品-" + UUID.randomUUID();
        jdbc.update("INSERT INTO products(shop_id,category_id,name,status) VALUES (?,?,?,'ON_SALE')",
                shopId, category, productName);
        Long product = jdbc.queryForObject("SELECT id FROM products WHERE name=?", Long.class, productName);
        jdbc.update("INSERT INTO skus(product_id,option_signature,price,stock) VALUES (?,?,40,1)",
                product, UUID.randomUUID().toString().replace("-", "").repeat(2));
        Long sku = jdbc.queryForObject("SELECT id FROM skus WHERE product_id=?", Long.class, product);
        jdbc.update("INSERT INTO orders (user_id,shop_id,total_amount,status,pay_expires_at,paid_at," +
                        "consignee_ciphertext,phone_ciphertext,province,city,district,detail_ciphertext,shipping_key_version) " +
                        "VALUES (?,?,?,'PAID',NOW(),NOW(),?,?,?,?,?,?,1)",
                buyer, shopId, new BigDecimal("40.00"), new byte[]{1}, new byte[]{1},
                "北京市", "北京市", "海淀区", new byte[]{1});
        Long orderId = jdbc.queryForObject("SELECT id FROM orders WHERE shop_id=? AND user_id=?",
                Long.class, shopId, buyer);
        orderIds.add(orderId);
        jdbc.update("INSERT INTO order_items(order_id,sku_id,product_name,sku_spec,quantity,unit_price) " +
                "VALUES (?,?,?,'标准版',1,40)", orderId, sku, productName);
        return new Fixture(merchant, buyer, shopId, orderId);
    }

    private Long user(String role) {
        String name = "shipment_concurrent_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO users (nickname) VALUES (?)", name);
        Long userId = jdbc.queryForObject("SELECT id FROM users WHERE nickname=?", Long.class, name);
        userIds.add(userId);
        jdbc.update("INSERT INTO user_accounts (user_id,username,password_hash,role,status) " +
                "VALUES (?,?,? ,?,'ACTIVE')", userId, name, "test-only", role);
        return userId;
    }

    private record Fixture(Long merchant, Long buyer, Long shopId, Long orderId) {
    }
}
