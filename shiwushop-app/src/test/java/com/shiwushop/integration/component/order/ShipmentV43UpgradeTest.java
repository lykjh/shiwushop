package com.shiwushop.integration.component.order;

import com.shiwushop.support.LegacyTradeFixture;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ShipmentV43UpgradeTest {
    private static final String URL = "jdbc:mysql://127.0.0.1:24306/shiwushop_trade_v43_upgrade_test"
            + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai";

    @Test
    void onlyUnsignedInTransitDeadlinesAndLegacyReceiptEventsAreRetired() throws Exception {
        String user = Objects.requireNonNull(System.getenv("SPRING_DATASOURCE_USERNAME"));
        String password = Objects.requireNonNull(System.getenv("SPRING_DATASOURCE_PASSWORD"));
        var data = new DriverManagerDataSource(URL, user, password);
        var jdbc = new JdbcTemplate(data);
        var latest = Flyway.configure().dataSource(data).locations("classpath:db/migration").load();
        if (jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()",
                Integer.class) == 0) {
            LegacyTradeFixture.prepareV39(URL, user, password);
            LegacyTradeFixture.flyway(URL, user, password, "42").migrate();
            assertEquals("42", latest.info().current().getVersion().getVersion());
            assertEquals("2026-01-13 00:00:00", jdbc.queryForObject(
                    "SELECT CAST(auto_confirm_at AS CHAR) FROM shipments WHERE id=9502 AND status='SHIPPED'", String.class));
            jdbc.update("""
                    INSERT INTO outbox_events(id,event_type,aggregate_type,aggregate_id,payload,status,next_attempt_at,
                      claim_token,claim_until) VALUES
                    (9811,'SHIPMENT_AUTO_CONFIRM','SHIPMENT',9502,JSON_OBJECT('shipmentId',9502),'PENDING',NOW(),'claim',NOW()),
                    (9812,'SHIPMENT_AUTO_CONFIRM','SHIPMENT',9501,JSON_OBJECT('shipmentId',9501),'PUBLISHED',NOW(),NULL,NULL),
                    (9813,'PRODUCT_CHANGED','PRODUCT',9203,JSON_OBJECT('productId',9203),'PENDING',NOW(),'other',NOW())
                    """);
            latest.migrate();
        }
        assertEquals("46", latest.info().current().getVersion().getVersion());
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM shipments WHERE id=9502 AND status='SHIPPED'
                  AND carrier_signed_at IS NULL AND auto_confirm_at IS NULL AND confirmed_at IS NULL
                """, Integer.class));
        assertEquals("2026-01-13 00:00:00", jdbc.queryForObject(
                "SELECT CAST(auto_confirm_at AS CHAR) FROM shipments WHERE id=9501 AND status='CONFIRMED'", String.class));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM outbox_events WHERE id=9811 AND status='DEAD'
                  AND payload->>'$.retired'='true' AND payload->>'$.shipmentId'='9502'
                  AND claim_token IS NULL AND claim_until IS NULL
                """, Integer.class));
        assertEquals("PUBLISHED", jdbc.queryForObject(
                "SELECT status FROM outbox_events WHERE id=9812 AND payload->>'$.retired'='true'", String.class));
        assertNull(jdbc.queryForObject("""
                SELECT payload->>'$.retired' FROM outbox_events WHERE id=9813 AND status='PENDING'
                  AND claim_token='other' AND claim_until IS NOT NULL
                """, String.class));
    }
}
