package com.shiwushop.trade.shipment;

import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.trade.service.ShipmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "shop.shipment.rocket-enabled", havingValue = "true", matchIfMissing = true)
public class ShipmentConfirmConsumer {
    private final ShipmentService shipmentService;

    public void handle(String payload) {
        // 旧数字载荷是事件编号，不能当包裹编号；存量期限由包裹到期扫描承接。
        if (payload != null && payload.matches("[1-9][0-9]*")) {
            log.info("shipment_legacy_message_ignored fallback=expiry_scan");
            return;
        }
        if (payload == null || !payload.matches("shipment:[1-9][0-9]*"))
            throw new IllegalArgumentException("物流消息必须为 shipment:正整数包裹编号");
        long shipmentId;
        try {
            shipmentId = Long.parseLong(payload.substring("shipment:".length()));
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("物流包裹编号超出范围", invalid);
        }
        // 原业务事务锁住订单、包裹并检查状态；重复消息不会重复收货或发放权益。
        if (!shipmentService.confirmDue(shipmentId))
            throw new IllegalStateException("物流消息提前到达，shipmentId=" + shipmentId);
        BusinessEventLog.committed("trade", "shipment_message_consumed", "shipment", shipmentId);
    }
}
