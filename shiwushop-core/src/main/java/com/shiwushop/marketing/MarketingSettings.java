package com.shiwushop.marketing;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * @param enabled 是否启用营销活动、报价和营销后台任务，默认关闭
 */
@Component
public record MarketingSettings(@Value("${shop.marketing.enabled:false}") boolean enabled) {
}
