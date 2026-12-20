package com.shiwushop.trade.shipment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnExpression("${shop.shipment.rocket-enabled:true} && ${shop.shipment.rocket-publisher-enabled:true}")
public class ShipmentRocketPublisher {
    private final RocketMQTemplate shipmentRocketTemplate;
    private final Clock clock;

    @TransactionalEventListener
    public void onSigned(ShipmentSignedEvent event) {
        String payload = "shipment:" + event.shipmentId();
        var message = MessageBuilder.withPayload(payload).setHeader(RocketMQHeaders.KEYS, payload).build();
        try {
            var receipt = shipmentRocketTemplate.syncSendDeliverTimeMills(
                    ShipmentRocketConfig.TOPIC + ":" + ShipmentRocketConfig.TAG, message,
                    event.deadline().atZone(clock.getZone()).toInstant().toEpochMilli());
            if (receipt.getSendStatus() == SendStatus.SEND_OK) {
                log.info("shipment_send transport=rocket shipmentId={} messageId={} deadline={}",
                        event.shipmentId(), receipt.getMsgId(), event.deadline());
            } else {
                log.warn("shipment_send_unknown shipmentId={} status={} fallback=expiry_scan",
                        event.shipmentId(), receipt.getSendStatus());
            }
        } catch (MessagingException | IllegalArgumentException failure) {
            if (failure.getCause() instanceof InterruptedException)
                Thread.currentThread().interrupt();
            // 签收已经提交；消息失败或进程中断由包裹到期扫描补偿。
            log.warn("shipment_send_failed shipmentId={} fallback=expiry_scan", event.shipmentId(), failure);
        }
    }
}
