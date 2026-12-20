package com.shiwushop.trade.locking;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.integration.redis.util.RedisLockRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
public class FlashCheckoutLockConfiguration {
    @Bean
    ThreadPoolTaskScheduler flashLockRenewalScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("flash-lock-renewal-");
        return scheduler;
    }

    @Bean
    RedisLockRegistry flashCheckoutLocks(RedisConnectionFactory connections,
                                        ThreadPoolTaskScheduler flashLockRenewalScheduler) {
        RedisLockRegistry registry = new RedisLockRegistry(connections, "shop:flash:checkout", 30_000);
        registry.setRenewalTaskScheduler(flashLockRenewalScheduler);
        registry.setRedisLockType(RedisLockRegistry.RedisLockType.PUB_SUB_LOCK);
        registry.setCacheCapacity(10_000);
        return registry;
    }
}
