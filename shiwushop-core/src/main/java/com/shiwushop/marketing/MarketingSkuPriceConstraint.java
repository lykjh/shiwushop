package com.shiwushop.marketing;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.mapper.MarketingActivityMapper;
import com.shiwushop.product.service.SkuPriceConstraint;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class MarketingSkuPriceConstraint implements SkuPriceConstraint {
    /** 管理活动版本、适用商品、优惠规则、预算提案和审核记录的持久化。 */
    private final MarketingActivityMapper mapper;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void check(Long skuId, BigDecimal newPrice) {
        var conflicts = mapper.priceConflicts(skuId, newPrice, LocalDateTime.now(businessClock));
        if (!conflicts.isEmpty())
            throw new BusinessException(409, "普通价不能低于已批准会员价，请先修订活动",
                    Map.of("reason", "INVALID_STATE", "activityIds", conflicts), null);
    }
}
