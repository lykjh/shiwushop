package com.shiwushop.merchant.service.impl;

import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.merchant.mapper.shop.ShopMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;

@Component
@Slf4j
public class ShopQualificationExpiry {
    private final ShopMapper shops;
    private final TransactionTemplate perShop;
    private final Clock businessClock;

    public ShopQualificationExpiry(ShopMapper shops, PlatformTransactionManager transactions, Clock businessClock) {
        this.shops = shops;
        this.perShop = new TransactionTemplate(transactions);
        this.perShop.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.businessClock = businessClock;
    }

    /** 请求按有效期即时判断，后台按店落库，避免下一家等待时占着前面店铺的锁。 */
    @Scheduled(fixedDelay = 5000)
    public void closeExpiredQualifications() {
        LocalDate today = LocalDate.now(businessClock);
        for (Long id : shops.selectExpiredQualificationIds(today)) {
            try {
                perShop.executeWithoutResult(tx -> {
                    if (shops.closeIfExpired(id, today) == 1)
                        BusinessEventLog.committed("merchant", "qualification_expired", "shop", id);
                });
            } catch (DataAccessException | TransactionException ex) {
                log.warn("店铺资质到期处理失败，下一轮重试 shopId={}", id, ex);
            }
        }
    }
}
