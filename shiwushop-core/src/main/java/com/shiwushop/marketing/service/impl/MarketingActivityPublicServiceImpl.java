package com.shiwushop.marketing.service.impl;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.MarketingSettings;
import com.shiwushop.marketing.mapper.MarketingActivityMapper;
import com.shiwushop.marketing.mapper.MarketingActivityPublicMapper;
import com.shiwushop.marketing.model.*;
import com.shiwushop.marketing.service.MarketingActivityPublicService;
import com.shiwushop.marketing.vo.ActivityPublicVO;
import com.shiwushop.product.service.TradingProductService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MarketingActivityPublicServiceImpl implements MarketingActivityPublicService {
    /** 读取可公开展示的活动、商品范围和优惠规则。 */
    private final MarketingActivityPublicMapper mapper;
    /** 管理活动版本、适用商品、优惠规则、预算提案和审核记录的持久化。 */
    private final MarketingActivityMapper activities;
    /** 交易使用的商品快照、规格和可售性。 */
    private final TradingProductService products;
    /** 提供营销功能开关。 */
    private final MarketingSettings settings;
    /** 将业务对象与 JSON 相互转换。 */
    private final ObjectMapper json;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;

    private void enabled() {
        if (!settings.enabled())
            throw new BusinessException(404, "营销功能尚未启用");
    }

    private ActivityPublicVO.Card card(MarketingActivity row) {
        return new ActivityPublicVO.Card(row.getId(), row.getActivityCode(), row.getVersionNo(), row.getName(),
                row.getActivityType(),
                row.getStatus(), row.getStartAt().atOffset(ZoneOffset.ofHours(8)),
                row.getEndAt().atOffset(ZoneOffset.ofHours(8)),
                Arrays.asList(json.readValue(row.getEligibleLevelCodes(), String[].class)), row.getRulesText());
    }

    @Override
    @Transactional(readOnly = true)
    public ActivityPublicVO.Page list(Long afterId, int size, String type, Long shop, Long sku) {
        enabled();
        var rows = mapper.list(afterId, size + 1, type, shop, sku, LocalDateTime.now(businessClock));
        boolean more = rows.size() > size;
        var items = rows.stream().limit(size).map(this::card).toList();
        return new ActivityPublicVO.Page(items, more, more ? items.getLast().id() : null);
    }

    @Override
    @Transactional(readOnly = true)
    public ActivityPublicVO detail(Long id) {
        enabled();
        var row = activities.find(id);
        if (row == null || !Set.of("APPROVED", "RUNNING", "PAUSED", "ENDED", "TERMINATED").contains(row.getStatus()))
            throw new BusinessException(404, "活动不存在");
        var card = card(row);
        var scopes = mapper.scopes(id);
        var catalog = products.cartProducts(
                scopes.stream().collect(Collectors.toMap(ActivityScope::getSkuId, s -> 1, (a, b) -> a)));
        var visible = scopes.stream().map(s -> {
            var draft = s.draft();
            return new ActivityPublicVO.Scope(s.getId(), s.getSkuId(), catalog.get(s.getSkuId()).product().getShopId(),
                    s.getScopeRole(),
                    draft.memberPrices(), s.getActivityPrice(), s.getPerUserLimit(), s.getSalesLimit(), s.getTeamSize(),
                    s.getParticipationSeconds(),
                    s.getBargainStartPrice(), s.getBargainTargetPrice(), s.getRequiredHelpers(), s.getDailyHelpLimit(),
                    s.getMaxOpenSessions(), s.getPointCostUnits());
        }).toList();
        var rule = mapper.coupon(id);
        ActivityPublicVO.CouponRule coupon =
                rule == null ? null : new ActivityPublicVO.CouponRule(rule.faceAmount(), rule.thresholdAmount(),
                        rule.perUserLimit(), rule.claimEndAt().atOffset(ZoneOffset.ofHours(8)), rule.validityDays(),
                        rule.fixedExpireAt() == null ? null : rule.fixedExpireAt().atOffset(ZoneOffset.ofHours(8)),
                        rule.grantMode(), rule.memberLevelCode());
        return new ActivityPublicVO(card.id(), card.activityCode(), card.versionNo(), card.name(), card.type(),
                card.status(), card.startAt(), card.endAt(),
                card.eligibleLevelCodes(), card.rulesText(), visible, mapper.tiers(id), coupon);
    }
}
