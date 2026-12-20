package com.shiwushop.unit.commerce.shipment;

import com.shiwushop.trade.shipment.*;
import org.apache.rocketmq.client.producer.*;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.*;
import org.springframework.transaction.TransactionDefinition;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShipmentSignedTransactionTest {
    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean RocketMQTemplate producer() { return mock(RocketMQTemplate.class); }
        @Bean ShipmentRocketPublisher publisher(RocketMQTemplate producer) {
            return new ShipmentRocketPublisher(producer, Clock.systemUTC());
        }
        @Bean TestTransactionManager transactionManager() { return new TestTransactionManager(); }
    }

    // 只验证 Spring 事务事件时序；数据库提交和回滚由真实集成用例验证。
    static class TestTransactionManager extends AbstractPlatformTransactionManager {
        int commits, rollbacks;
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { }
        @Override protected void doCommit(DefaultTransactionStatus status) { commits++; }
        @Override protected void doRollback(DefaultTransactionStatus status) { rollbacks++; }
    }

    final ShipmentSignedEvent event = new ShipmentSignedEvent(8L, LocalDateTime.now(Clock.systemUTC()).plusDays(3));

    @Test
    void sendsOnlyAfterTransactionCommits() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var producer = context.getBean(RocketMQTemplate.class);
            clearInvocations(producer);
            var receipt = new SendResult();
            receipt.setSendStatus(SendStatus.SEND_OK);
            when(producer.syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong())).thenReturn(receipt);
            var manager = context.getBean(TestTransactionManager.class);
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                context.publishEvent(event);
                verifyNoInteractions(producer);
            });
            verify(producer).syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong());
            assertEquals(1, manager.commits);
        }
    }

    @Test
    void rollbackAndEventsOutsideTransactionNeverSend() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var manager = context.getBean(TestTransactionManager.class);
            clearInvocations(context.getBean(RocketMQTemplate.class));
            new TransactionTemplate(manager).executeWithoutResult(status -> {
                context.publishEvent(event);
                status.setRollbackOnly();
            });
            context.publishEvent(event);
            verifyNoInteractions(context.getBean(RocketMQTemplate.class));
            assertEquals(1, manager.rollbacks);
            assertEquals(0, manager.commits);
        }
    }

    @Test
    void sendFailureAfterCommitCannotRollBackSigning() {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            var producer = context.getBean(RocketMQTemplate.class);
            clearInvocations(producer);
            when(producer.syncSendDeliverTimeMills(anyString(), any(Message.class), anyLong()))
                    .thenThrow(new MessagingException("broker unavailable"));
            var manager = context.getBean(TestTransactionManager.class);
            assertDoesNotThrow(() -> new TransactionTemplate(manager)
                    .executeWithoutResult(status -> context.publishEvent(event)));
            assertEquals(1, manager.commits);
            assertEquals(0, manager.rollbacks);
        }
    }
}
