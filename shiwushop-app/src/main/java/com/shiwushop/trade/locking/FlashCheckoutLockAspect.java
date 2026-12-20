package com.shiwushop.trade.locking;

import com.shiwushop.common.BusinessException;
import com.shiwushop.trade.dto.cart.DirectCheckoutDTO;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.integration.redis.util.RedisLockRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;

/** 在事务拦截器外排队，等待中的秒杀请求不持有数据库连接。 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
@RequiredArgsConstructor
public class FlashCheckoutLockAspect {
    private final RedisLockRegistry flashCheckoutLocks;

    @Around(value = "execution(* com.shiwushop.trade.service.CheckoutService.checkoutDirect(..))"
            + " && args(userId,dto)", argNames = "call,userId,dto")
    public Object checkout(ProceedingJoinPoint call, Long userId, DirectCheckoutDTO dto) throws Throwable {
        if (!"FLASH".equals(dto.getBusinessType()) || dto.getSkuId() == null)
            return call.proceed();
        // 只串行同一买家对同一 SKU 的请求，不让不同买家在整笔事务外排队。
        Lock lock = flashCheckoutLocks.obtain("sku:" + dto.getSkuId() + ":buyer:" + userId);
        try {
            if (!lock.tryLock(3, TimeUnit.SECONDS))
                throw new BusinessException(429, "秒杀请求繁忙，请稍后重试");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "秒杀请求已中断，请稍后重试", interrupted);
        } catch (DataAccessException unavailable) {
            throw new BusinessException(503, "秒杀服务暂不可用，请稍后重试", unavailable);
        }
        try {
            return call.proceed();
        } finally {
            // 内部调用若已有外层事务，必须等它提交或回滚后才放锁。
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        lock.unlock();
                    }
                });
            } else {
                lock.unlock();
            }
        }
    }
}
