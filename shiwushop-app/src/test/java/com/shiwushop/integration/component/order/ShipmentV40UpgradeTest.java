package com.shiwushop.integration.component.order;

import com.shiwushop.support.LegacyTradeFixture;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShipmentV40UpgradeTest {
    private static final String URL = "jdbc:mysql://127.0.0.1:24306/shiwushop_trade_migration_test4_20261106"
            + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai";

    @Test
    void upgradesLegacyShipmentAndRefundFactsFromV39() throws Exception {
        String user = Objects.requireNonNull(System.getenv("SPRING_DATASOURCE_USERNAME"));
        String password = Objects.requireNonNull(System.getenv("SPRING_DATASOURCE_PASSWORD"));
        try (Connection db = DriverManager.getConnection(URL, user, password)) {
            if (scalar(db, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()") > 0) {
                Flyway existing = Flyway.configure().dataSource(URL, user, password)
                        .locations("classpath:db/migration").load();
                assertEquals("40", existing.info().current().getVersion().getVersion());
                verifyBackfill(db);
                return;
            }
        }
        LegacyTradeFixture.prepareV39(URL, user, password);

        Flyway after = Flyway.configure().dataSource(URL, user, password)
                .locations("classpath:db/migration").target(MigrationVersion.fromVersion("40")).load();
        after.migrate();
        assertEquals("40", after.info().current().getVersion().getVersion());
        try (Connection db = DriverManager.getConnection(URL, user, password)) {
            verifyBackfill(db);
        }
    }

    private void verifyBackfill(Connection db) throws Exception {
            assertEquals(2, scalar(db, "SELECT quantity FROM shipment_items WHERE shipment_id=9501 AND order_item_id=9401"));
            assertEquals(2, scalar(db, "SELECT quantity FROM shipment_items WHERE shipment_id=9502 AND order_item_id=9402"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM shipment_items WHERE shipment_id=9503"));
            assertEquals("COMPLETE", value(db, "SELECT allocation_state FROM shipments WHERE id=9501"));
            assertEquals("NEEDS_REVIEW", value(db, "SELECT allocation_state FROM shipments WHERE id=9503"));
            assertEquals("UNSHIPPED", value(db, "SELECT source_kind FROM after_sale_items WHERE id=9701"));
            assertEquals("SHIPMENT", value(db, "SELECT source_kind FROM after_sale_items WHERE id=9702"));
            assertEquals(9502, scalar(db, "SELECT source_shipment_id FROM after_sale_items WHERE id=9702"));
            assertEquals("LEGACY_UNKNOWN", value(db, "SELECT source_kind FROM after_sale_items WHERE id=9703"));
            assertEquals("2026-01-04 00:00:00", value(db, "SELECT CAST(fully_received_at AS CHAR) FROM orders WHERE id=9301"));
            assertEquals(0, scalar(db, "SELECT COUNT(*) FROM orders WHERE id IN (9302,9303) AND fully_received_at IS NOT NULL"));
    }

    private int scalar(Connection db, String query) throws Exception {
        try (Statement sql = db.createStatement(); ResultSet rows = sql.executeQuery(query)) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private String value(Connection db, String query) throws Exception {
        try (Statement sql = db.createStatement(); ResultSet rows = sql.executeQuery(query)) {
            rows.next();
            return rows.getString(1);
        }
    }
}
