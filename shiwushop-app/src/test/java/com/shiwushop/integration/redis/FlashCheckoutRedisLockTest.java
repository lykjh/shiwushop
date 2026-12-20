package com.shiwushop.integration.redis;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.integration.redis.util.RedisLockRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class FlashCheckoutRedisLockTest {
    @Test
    void independentClientsSerializeAndRenewUntilRelease() throws Exception {
        assertEquals("127.0.0.1", System.getProperty("spring.data.redis.host"));
        Integer port = Integer.getInteger("spring.data.redis.port");
        assertNotNull(port, "必须显式指定隔离 Redis 端口");
        assertNotEquals(6379, port);
        assertEquals(12, Integer.getInteger("spring.data.redis.database"));
        String prefix = "dev:flash-lock-test:" + UUID.randomUUID();
        var connectionsA = new LettuceConnectionFactory("127.0.0.1", port);
        var connectionsB = new LettuceConnectionFactory("127.0.0.1", port);
        connectionsA.setDatabase(12); connectionsB.setDatabase(12);
        connectionsA.afterPropertiesSet(); connectionsB.afterPropertiesSet();
        var scheduler = new ThreadPoolTaskScheduler(); scheduler.initialize();
        var registryA = new RedisLockRegistry(connectionsA, prefix, 1_000);
        var registryB = new RedisLockRegistry(connectionsB, prefix, 1_000);
        registryA.setRenewalTaskScheduler(scheduler);
        registryB.setRenewalTaskScheduler(scheduler);
        registryA.setRedisLockType(RedisLockRegistry.RedisLockType.PUB_SUB_LOCK);
        registryB.setRedisLockType(RedisLockRegistry.RedisLockType.PUB_SUB_LOCK);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = registryA.obtain("shop:1");
            var b = registryB.obtain("shop:1");
            a.lock();
            try {
                // 等待超过租约仍抢不到，证明续期生效，而非仅验证本地线程锁。
                assertFalse(pool.submit(() -> b.tryLock(2_200, TimeUnit.MILLISECONDS)).get(5, TimeUnit.SECONDS));
            } finally { a.unlock(); }
            assertTrue(b.tryLock(2, TimeUnit.SECONDS)); b.unlock();
            var start = new CountDownLatch(1);
            var active = new AtomicInteger();
            var maximum = new AtomicInteger();
            var completed = new AtomicInteger();
            var first = pool.submit(() -> exercise(registryA, start, active, maximum, completed));
            var second = pool.submit(() -> exercise(registryB, start, active, maximum, completed));
            start.countDown();
            first.get(20, TimeUnit.SECONDS); second.get(20, TimeUnit.SECONDS);
            assertEquals(200, completed.get());
            assertEquals(1, maximum.get());
        } finally {
            registryA.destroy(); registryB.destroy(); scheduler.shutdown();
            new StringRedisTemplate(connectionsA).delete(prefix + ":shop:1");
            connectionsA.destroy(); connectionsB.destroy();
        }
    }

    private static void exercise(RedisLockRegistry registry, CountDownLatch start, AtomicInteger active,
                                 AtomicInteger maximum, AtomicInteger completed) {
        try {
            start.await();
            for (int i = 0; i < 100; i++) {
                var lock = registry.obtain("shop:1");
                assertTrue(lock.tryLock(5, TimeUnit.SECONDS));
                try {
                    maximum.accumulateAndGet(active.incrementAndGet(), Math::max);
                    completed.incrementAndGet();
                } finally { active.decrementAndGet(); lock.unlock(); }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new AssertionError(e);
        }
    }
}
