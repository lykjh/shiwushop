package com.shiwushop.integration.component.commerce;

import com.shiwushop.trade.mapper.order.OrderMapper;

import com.shiwushop.aftersale.mapper.refund.RefundAttemptMapper;
import com.shiwushop.trade.mapper.shipment.ShipmentMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;


@SpringBootTest
@Transactional
class BackgroundJobsIntegrationTests {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private OrderMapper orders;
    @Autowired
    private RefundAttemptMapper refunds;
    @Autowired
    private ShipmentMapper shipments;
    @Test
    void readsBacklogAgesWithoutOutbox() {
        LocalDateTime now = LocalDateTime.now();
        assertDoesNotThrow(() -> orders.oldestExpiredSeconds(now));
        assertDoesNotThrow(() -> refunds.oldestUnresolvedSeconds(now.minusSeconds(10), now));
        assertDoesNotThrow(() -> shipments.dueBacklog(now));
    }
}
