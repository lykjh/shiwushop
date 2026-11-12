package com.shiwushop.marketing;

import com.shiwushop.marketing.service.MarketingBargainExpiryService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "shop.marketing.enabled", havingValue = "true")
public class MarketingBargainExpiryScheduler {
    /** 查找并关闭到期砍价单，释放对应参与和名额。 */
    private final MarketingBargainExpiryService bargains;

    @Scheduled(fixedDelay = 5000)
    public void expire() {
        for (long id : bargains.due())
            bargains.expire(id);
    }
}
