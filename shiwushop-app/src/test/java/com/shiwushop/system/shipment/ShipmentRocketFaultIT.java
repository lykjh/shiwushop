package com.shiwushop.system.shipment;

import com.shiwushop.support.CommerceFixture;
import com.shiwushop.support.RocketFaultApp;
import com.shiwushop.trade.shipment.ShipmentRocketConfig;
import org.apache.rocketmq.client.apis.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** 只访问固定的独立测试库/端口；所有故障作用于本用例创建的进程、样本和专用 Broker。 */
@TestMethodOrder(MethodOrderer.MethodName.class)
class ShipmentRocketFaultIT {
    @org.junit.jupiter.api.extension.RegisterExtension
    final org.junit.jupiter.api.extension.TestWatcher outcomes = new org.junit.jupiter.api.extension.TestWatcher() {
        @Override
        public void testFailed(org.junit.jupiter.api.extension.ExtensionContext context, Throwable failure) {
            System.out.println("FAULT_FAILED " + context.getDisplayName());
            failure.printStackTrace(System.out);
        }

        @Override
        public void testSuccessful(org.junit.jupiter.api.extension.ExtensionContext context) {
            System.out.println("FAULT_PASSED " + context.getDisplayName());
        }
    };
    final JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:23306/shiwushop_rocket?serverTimezone=Asia/Shanghai", "shiwushop",
            "test-shiwushop"));
    final List<Sample> samples = new ArrayList<>();

    record Sample(long shipment, long order, LocalDateTime due) {
    }

    @Test
    void missingMessageIsRecoveredAfterProcessRestart() throws Exception {
        CommerceFixture fixture = null;
        try {
            Sample sample;
            try (var app = new RocketFaultApp("sign-without-mq", false, false, false)) {
                fixture = new CommerceFixture(jdbc, RocketFaultApp.BASE);
                sample = ship(fixture, LocalDateTime.now().minusSeconds(1));
                assertEquals("SHIPPED", shipmentState(sample));
                assertEquals(0, audits(sample));
            }
            try (var restarted = new RocketFaultApp("expiry-after-restart", false, false, true)) {
                await(45, () -> "CONFIRMED".equals(shipmentState(sample)));
                once(sample);
                unchangedMoney(fixture);
            }
        } finally {
            clearEvidenceRows();
            if (fixture != null) fixture.close();
        }
    }

    @Test
    void duplicateRocketDeliveriesKeepOneAudit() throws Exception {
        try (var app = new RocketFaultApp("duplicate-delivery", true, false, false);
             var fixture = new CommerceFixture(jdbc, RocketFaultApp.BASE)) {
            try {
                var sample = ship(fixture, LocalDateTime.now().minusSeconds(1));
                String first = send(sample), second = send(sample);
                await(30, () -> read(app.log).contains(
                        "shipment_commit transport=rocket payload=shipment:" + sample.shipment + " messageId=" + first)
                        && read(app.log).contains(
                        "shipment_commit transport=rocket payload=shipment:" + sample.shipment + " messageId=" + second));
                once(sample);
                unchangedMoney(fixture);
            } finally {
                clearEvidenceRows();
            }
        }
    }

    Sample ship(CommerceFixture fixture, LocalDateTime due) throws Exception {
        long order = fixture.order("fault-" + UUID.randomUUID());
        jdbc.update("UPDATE orders SET status='PAID',paid_at=NOW() WHERE id=?", order);
        var result = fixture.merchantClient.post(
                "/merchant/shops/" + fixture.catalog.shop + "/orders/" + order + "/shipment",
                Map.of("carrierName", "顺丰", "trackingNo", "SF-FAULT"));
        assertEquals(200, result.statusCode(), result.body());
        long shipment = jdbc.queryForObject("SELECT id FROM shipments WHERE order_id=?", Long.class, order);
        var signed = fixture.merchantClient.post(
                "/merchant/shops/" + fixture.catalog.shop + "/orders/" + order
                        + "/shipments/" + shipment + "/simulate-tracking", Map.of("step", "SIGNED"));
        assertEquals(200, signed.statusCode(), signed.body());
        var original = jdbc.queryForMap("SELECT carrier_signed_at,auto_confirm_at FROM shipments WHERE id=?", shipment);
        assertEquals(((LocalDateTime) original.get("carrier_signed_at")).plusDays(3), original.get("auto_confirm_at"));
        due = due.withNano(0);
        jdbc.update("UPDATE shipments SET shipped_at=?,carrier_signed_at=?,auto_confirm_at=? WHERE id=?",
                due.minusDays(4), due.minusDays(3), due, shipment);
        var sample = new Sample(shipment, order, due);
        samples.add(sample);
        return sample;
    }

    String shipmentState(Sample s) {
        return jdbc.queryForObject("SELECT status FROM shipments WHERE id=?", String.class, s.shipment);
    }

    int audits(Sample s) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_events WHERE action='SHIPMENT_CONFIRMED_BY_SYSTEM' AND target_id=?",
                Integer.class, s.shipment);
    }

    void once(Sample s) {
        assertEquals("CONFIRMED", shipmentState(s));
        assertEquals(1, audits(s));
        assertEquals(s.due, jdbc.queryForObject("SELECT auto_confirm_at FROM shipments WHERE id=?", LocalDateTime.class,
                s.shipment));
    }

    void unchangedMoney(CommerceFixture fixture) {
        for (var s : samples) {
            var row = jdbc.queryForMap("SELECT total_amount,status FROM orders WHERE id=?", s.order);
            assertEquals(new java.math.BigDecimal("19.90"), row.get("total_amount"));
            assertEquals("PAID", row.get("status"));
        }
        assertEquals(20 - samples.size(),
                jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.sku));
        assertEquals(samples.size(),
                jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE sku_id=?", Integer.class,
                        fixture.sku));
    }

    void clearEvidenceRows() {
        for (var s : samples)
            jdbc.update("DELETE FROM audit_events WHERE target_type='SHIPMENT' AND target_id=?", s.shipment);
    }

    String send(Sample s) throws Exception {
        var provider = ClientServiceProvider.loadService();
        try (var producer = provider.newProducerBuilder().setClientConfiguration(ClientConfiguration.newBuilder()
                        .setEndpoints("localhost:28081").enableSsl(false).build()).setTopics(ShipmentRocketConfig.TOPIC)
                .setMaxAttempts(1).build()) {
            return producer.send(
                    provider.newMessageBuilder().setTopic(ShipmentRocketConfig.TOPIC).setTag(ShipmentRocketConfig.TAG)
                            .setKeys("shipment:" + s.shipment)
                            .setBody(("shipment:" + s.shipment).getBytes(StandardCharsets.UTF_8))
                            .setDeliveryTimestamp(System.currentTimeMillis() + 2000).build()).getMessageId().toString();
        }
    }

    static void await(int seconds, BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
        while (System.nanoTime() < end) {
            if (condition.getAsBoolean())
                return;
            Thread.sleep(100);
        }
        assertTrue(condition.getAsBoolean(), "condition not met in " + seconds + " seconds");
    }

    static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }
}
