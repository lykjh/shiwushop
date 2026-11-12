package com.shiwushop.marketing;

import com.shiwushop.marketing.service.MarketingGroupExpiryService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "shop.marketing.enabled", havingValue = "true")
public class MarketingGroupExpiryScheduler {
    /** 推进到期未成团的拼团，并关闭其成团履约资格。 */
    private final MarketingGroupExpiryService groups;

    @Scheduled(fixedDelay = 5000)
    public void expire() {
        for (long id : groups.due())
            groups.expire(id);
    }
}
