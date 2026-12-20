package com.shiwushop.unit.commerce.shipment;

import com.shiwushop.trade.shipment.*;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.mockito.ArgumentCaptor;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShipmentRocketPublisherTest {
    final Clock clock = Clock.fixed(Instant.parse("2026-11-19T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
    final RocketMQTemplate producer = mock(RocketMQTemplate.class);
    final ShipmentRocketPublisher publisher = new ShipmentRocketPublisher(producer, clock);
    final ShipmentSignedEvent event = new ShipmentSignedEvent(8L, LocalDateTime.now(clock).plusDays(3));

    @Test
    void sendsShipmentIdAtExactThreeDayDeadlineWithoutExtraDelay() {
        var receipt = new SendResult();
        receipt.setSendStatus(SendStatus.SEND_OK);
        when(producer.syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong())).thenReturn(receipt);
        publisher.onSigned(event);
        ArgumentCaptor<Message> message = ArgumentCaptor.forClass(Message.class);
        verify(producer).syncSendDeliverTimeMills(eq(ShipmentRocketConfig.TOPIC + ":" + ShipmentRocketConfig.TAG),
                message.capture(), eq(clock.millis() + Duration.ofDays(3).toMillis()));
        assertEquals("shipment:8", message.getValue().getPayload());
        assertEquals("shipment:8", message.getValue().getHeaders().get(RocketMQHeaders.KEYS));
    }

    @Test
    void ambiguousReceiptDoesNotUndoSigningOrResendInline() {
        var receipt = new SendResult();
        receipt.setSendStatus(SendStatus.FLUSH_DISK_TIMEOUT);
        when(producer.syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong())).thenReturn(receipt);
        assertDoesNotThrow(() -> publisher.onSigned(event));
        verify(producer).syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong());
        verifyNoMoreInteractions(producer);
    }

    @Test
    void sendFailureLeavesCommittedDeadlineForExpiryScanner() {
        when(producer.syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong()))
                .thenThrow(new MessagingException("timeout"));
        assertDoesNotThrow(() -> publisher.onSigned(event));
    }

    @Test
    void brokerRejectionDoesNotReportSigningFailureAfterCommit() {
        when(producer.syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong()))
                .thenThrow(new IllegalArgumentException("timer limit"));
        assertDoesNotThrow(() -> publisher.onSigned(event));
    }

    @Test
    void interruptionIsPreserved() {
        when(producer.syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong()))
                .thenThrow(new MessagingException("interrupted", new InterruptedException()));
        try {
            publisher.onSigned(event);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
