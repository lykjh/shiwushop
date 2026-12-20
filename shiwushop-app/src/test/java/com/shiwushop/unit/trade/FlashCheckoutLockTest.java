package com.shiwushop.unit.trade;

import com.shiwushop.common.BusinessException;
import com.shiwushop.trade.dto.cart.CheckoutDTO;
import com.shiwushop.trade.dto.cart.DirectCheckoutDTO;
import com.shiwushop.trade.locking.FlashCheckoutLockAspect;
import com.shiwushop.trade.service.CheckoutService;
import com.shiwushop.trade.vo.order.CheckoutVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.integration.redis.util.RedisLockRegistry;
import org.springframework.integration.support.locks.DistributedLock;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlashCheckoutLockTest {
    AnnotationConfigApplicationContext context;
    RedisLockRegistry registry;
    DistributedLock lock;
    List<String> events;
    CheckoutService checkout;
    DirectCheckoutDTO dto;
    TestTransactions transactions;

    @BeforeEach
    void setUp() throws Exception {
        context = new AnnotationConfigApplicationContext(Config.class);
        registry = context.getBean(RedisLockRegistry.class);
        transactions = context.getBean(TestTransactions.class);
        events = transactions.events;
        checkout = context.getBean(CheckoutService.class);
        lock = mock(DistributedLock.class);
        when(registry.obtain("sku:5:buyer:1")).thenReturn(lock);
        when(registry.obtain("sku:5:buyer:-1")).thenReturn(lock);
        when(lock.tryLock(3, TimeUnit.SECONDS)).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            events.add("lock");
            return true;
        });
        doAnswer(invocation -> { events.add("unlock"); return null; }).when(lock).unlock();
        dto = new DirectCheckoutDTO(); dto.setBusinessType("FLASH"); dto.setSkuId(5L);
    }

    @AfterEach
    void close() {
        context.close();
        Thread.interrupted();
    }

    @Test
    void acquiresBeforeTransactionAndReleasesAfterCommit() {
        checkout.checkoutDirect(1L, dto);
        assertEquals(List.of("lock", "begin", "checkout", "commit", "unlock"), events);
    }

    @Test
    void releasesAfterRollback() {
        var error = assertThrows(BusinessException.class, () -> checkout.checkoutDirect(-1L, dto));
        assertEquals(409, error.getCode());
        assertEquals(List.of("lock", "begin", "checkout", "rollback", "unlock"), events);
    }

    @Test
    void busyDoesNotStartTransaction() throws Exception {
        doReturn(false).when(lock).tryLock(3, TimeUnit.SECONDS);
        assertEquals(429, assertThrows(BusinessException.class,
                () -> checkout.checkoutDirect(1L, dto)).getCode());
        assertTrue(events.isEmpty());
        verify(lock, never()).unlock();
    }

    @Test
    void redisFailureDoesNotFallBackToDatabase() throws Exception {
        doThrow(new DataAccessResourceFailureException("unavailable"))
                .when(lock).tryLock(3, TimeUnit.SECONDS);
        assertEquals(503, assertThrows(BusinessException.class,
                () -> checkout.checkoutDirect(1L, dto)).getCode());
        assertTrue(events.isEmpty());
        verify(lock, never()).unlock();
    }

    @Test
    void interruptionIsPreservedAndDoesNotStartTransaction() throws Exception {
        doThrow(new InterruptedException()).when(lock).tryLock(3, TimeUnit.SECONDS);
        assertEquals(503, assertThrows(BusinessException.class,
                () -> checkout.checkoutDirect(1L, dto)).getCode());
        assertTrue(Thread.currentThread().isInterrupted());
        assertTrue(events.isEmpty());
    }

    @Test
    void normalCheckoutDoesNotUseFlashLock() {
        dto.setBusinessType("NORMAL");
        checkout.checkoutDirect(1L, dto);
        verifyNoInteractions(registry);
        assertEquals(List.of("begin", "checkout", "commit"), events);
    }

    @Test
    void differentSkuUsesDifferentLockKey() throws Exception {
        DistributedLock other = mock(DistributedLock.class);
        when(registry.obtain("sku:99:buyer:1")).thenReturn(other);
        when(other.tryLock(3, TimeUnit.SECONDS)).thenReturn(true);
        dto.setSkuId(99L);
        checkout.checkoutDirect(1L, dto);
        verifyNoInteractions(lock);
        verify(other).unlock();
    }

    @Test
    void differentBuyerOnSameSkuDoesNotWaitOnFirstBuyerLock() throws Exception {
        DistributedLock other = mock(DistributedLock.class);
        when(registry.obtain("sku:5:buyer:2")).thenReturn(other);
        when(other.tryLock(3, TimeUnit.SECONDS)).thenReturn(true);
        checkout.checkoutDirect(2L, dto);
        verifyNoInteractions(lock);
        verify(other).unlock();
    }

    @Test
    void existingTransactionRetainsLockUntilItsCompletion() throws Exception {
        doReturn(true).when(lock).tryLock(3, TimeUnit.SECONDS);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            checkout.checkoutDirect(1L, dto);
            verify(lock, never()).unlock();
            status.setRollbackOnly();
        });
        assertEquals(List.of("begin", "checkout", "rollback", "unlock"), events);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAspectJAutoProxy
    @EnableTransactionManagement
    static class Config {
        @Bean RedisLockRegistry registry() { return mock(RedisLockRegistry.class); }
        @Bean TestTransactions transactions() { return new TestTransactions(); }
        @Bean FlashCheckoutLockAspect aspect(RedisLockRegistry registry) {
            return new FlashCheckoutLockAspect(registry);
        }
        @Bean CheckoutService checkout(TestTransactions transactions) { return new StubCheckout(transactions.events); }
    }

    static class StubCheckout implements CheckoutService {
        final List<String> events;
        StubCheckout(List<String> events) { this.events = events; }
        @Override public CheckoutVO checkoutSelected(Long user, CheckoutDTO dto) { throw new UnsupportedOperationException(); }
        @Override @Transactional public CheckoutVO checkoutDirect(Long user, DirectCheckoutDTO dto) {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            events.add("checkout");
            if (user < 0) throw new BusinessException(409, "rollback");
            return null;
        }
    }

    static class TestTransactions extends AbstractPlatformTransactionManager {
        final List<String> events = new ArrayList<>();
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected boolean isExistingTransaction(Object transaction) {
            return TransactionSynchronizationManager.isActualTransactionActive();
        }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { events.add("begin"); }
        @Override protected void doCommit(DefaultTransactionStatus status) { events.add("commit"); }
        @Override protected void doRollback(DefaultTransactionStatus status) { events.add("rollback"); }
    }
}
