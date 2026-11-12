package com.shiwushop.trade.shipment;

import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.trade.mapper.shipment.ShipmentMapper;

import java.time.Clock;
import java.time.LocalDateTime;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "shop.shipment.expiry-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class ShipmentExpiryJob {
    /** 处理商家发货、包裹查询和买家确认收货。 */
    private final ShipmentService shipmentService;
    /** 读写订单包裹、收货状态和自动确认收货待处理数据。 */
    private final ShipmentMapper shipmentMapper;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock clock;
    /** 物流后台任务每轮扫描和处理的时间预算，单位为毫秒，默认 20000。 */
    @Value("${shop.shipment.scan-budget-ms:20000}")
    private long scanBudgetMillis = 20000;

    /** 在单轮时间预算内逐个确认到期运单，失败项留待下一轮。 */
    @Scheduled(initialDelayString = "${shop.shipment.scan-delay-ms}",
            fixedDelayString = "${shop.shipment.scan-delay-ms}", scheduler = "shipmentExpiryScheduler")
    public void confirmDue() {
        long started = System.nanoTime();
        int processed = 0;
        int failed = 0;
        for (Long shipmentId : shipmentService.dueShipmentIds()) {
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= scanBudgetMillis)
                break;
            processed++;
            try {
                shipmentService.confirmDue(shipmentId);
            } catch (RuntimeException failure) {
                failed++;
                log.warn("自动确认收货失败，shipmentId={}", shipmentId, failure);
            }
        }
        log.info("物流到期扫描 processed={} failed={} durationMs={} overdueSeconds={} overdueCount={}", processed,
                failed,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                shipmentMapper.oldestDueSeconds(LocalDateTime.now(clock)),
                shipmentMapper.dueCount(LocalDateTime.now(clock)));
    }
}
