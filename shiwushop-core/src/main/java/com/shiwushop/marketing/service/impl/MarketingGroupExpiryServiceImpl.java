package com.shiwushop.marketing.service.impl;

import com.shiwushop.marketing.MarketingSettings;
import com.shiwushop.marketing.mapper.MarketingGroupMapper;
import com.shiwushop.marketing.mapper.MarketingOrderSourceMapper;
import com.shiwushop.marketing.service.MarketingGroupExpiryService;
import com.shiwushop.merchant.service.ShopService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MarketingGroupExpiryServiceImpl implements MarketingGroupExpiryService {
    /** 查询可公开拼团及推进到期未成团记录。 */
    private final MarketingGroupMapper groups;
    /** 保存活动下单的参与记录、拼团席位、砍价关联和积分兑换事实。 */
    private final MarketingOrderSourceMapper sources;
    /** 处理店铺的公开读取、管理及归属变更。 */
    private final ShopService shops;
    /** 提供营销功能开关。 */
    private final MarketingSettings settings;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock clock;

    @Override
    public List<Long> due() {
        return settings.enabled() ? groups.due(now()) : List.of();
    }

    @Override
    @Transactional
    public void expire(long groupId) {
        var shopId = groups.shopId(groupId);
        if (shopId == null) return;
        shops.lockById(shopId);
        var group = sources.lockGroup(groupId);
        var now = now();
        if (group != null && "FORMING".equals(group.status()) && !group.expiresAt().isAfter(now))
            groups.fail(groupId, now);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }
}
