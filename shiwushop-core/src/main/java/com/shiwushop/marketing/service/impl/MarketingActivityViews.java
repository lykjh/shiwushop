package com.shiwushop.marketing.service.impl;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.dto.BudgetProposal;
import com.shiwushop.marketing.dto.TierDraft;
import com.shiwushop.marketing.mapper.MarketingActivityPageMapper;
import com.shiwushop.marketing.mapper.MarketingActivityPageMapper.Budget;
import com.shiwushop.marketing.mapper.MarketingActivityPageMapper.Tier;
import com.shiwushop.marketing.model.ActivityCouponRule;
import com.shiwushop.marketing.model.ActivityScope;
import com.shiwushop.marketing.model.MarketingActivity;
import com.shiwushop.marketing.vo.ActivityAdminVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.*;

@Component
@RequiredArgsConstructor
class MarketingActivityViews {
    private final MarketingActivityPageMapper pages;
    private final ObjectMapper json;

    List<ActivityAdminVO> page(List<MarketingActivity> rows, Long shop, LocalDateTime now) {
        if (rows.isEmpty())
            return List.of();
        var ids = rows.stream().map(MarketingActivity::getId).toList();
        var scopes = pages.scopes(ids).stream().collect(groupingBy(ActivityScope::getActivityId,
                mapping(s -> new ActivityAdminVO.Scope(s.getId(), s.getShopId(), s.draft()), toList())));
        var budgets = pages.budgets(ids).stream().collect(groupingBy(Budget::activityId));
        var tiers = pages.tiers(ids).stream().collect(groupingBy(Tier::activityId, mapping(Tier::draft, toList())));
        var coupons = pages.coupons(ids).stream().collect(toMap(ActivityCouponRule::activityId, identity()));
        return rows.stream().map(row -> {
            Long id = row.getId();
            var funds = budgets.getOrDefault(id, List.of());
            var proposals = funds.stream().map(Budget::proposal).toList();
            var full = assemble(row, now, scopes.getOrDefault(id, List.of()), tiers.getOrDefault(id, List.of()),
                    coupons.get(id), proposals, funds.stream().allMatch(Budget::agreed));
            return visibleTo(full, shop);
        }).toList();
    }

    ActivityAdminVO assemble(MarketingActivity row, LocalDateTime now, List<ActivityAdminVO.Scope> scopes,
                             List<TierDraft> tiers, ActivityCouponRule coupon, List<BudgetProposal> proposals,
                             boolean agreed) {
        String status = hasEnded(row, now) ? "ENDED" : row.getStatus();
        return new ActivityAdminVO(row.getId(), row.getActivityCode(), row.getVersionNo(), status,
                row.getName(), row.getActivityType(), offset(row.getStartAt()), offset(row.getEndAt()),
                Arrays.asList(json.readValue(row.getEligibleLevelCodes(), String[].class)), row.getRulesText(), scopes,
                tiers, coupon == null ? null : coupon.draft(), proposals,
                offset(row.getCreatedAt()), row.getReviewedAt() == null ? null : offset(row.getReviewedAt()),
                row.getReviewReason(), agreed);
    }

    static boolean hasEnded(MarketingActivity row, LocalDateTime now) {
        return Set.of("APPROVED", "RUNNING", "PAUSED").contains(row.getStatus()) && !row.getEndAt().isAfter(now);
    }

    private static OffsetDateTime offset(LocalDateTime value) {
        return value.atOffset(ZoneOffset.ofHours(8));
    }

    static void requireVisible(ActivityAdminVO full, Long shop) {
        if (shop != null && full.scopes().stream().noneMatch(scope -> shop.equals(scope.shopId())))
            throw new BusinessException(404, "活动不存在");
    }

    /** 先按全部参与方计算协议状态，再裁剪本店可见的范围、赠品和预算。 */
    static ActivityAdminVO visibleTo(ActivityAdminVO full, Long shop) {
        if (shop == null)
            return full;
        requireVisible(full, shop);
        var ownScopes = full.scopes().stream().filter(s -> shop.equals(s.shopId())).toList();
        var ownSkuIds = ownScopes.stream().map(s -> s.draft().skuId()).collect(toSet());
        var tiers = full.tiers().stream().filter(t -> t.giftSkuId() == null || ownSkuIds.contains(t.giftSkuId())).toList();
        var proposals = full.budgetProposals().stream().filter(b -> shop.equals(b.shopId())).toList();
        return new ActivityAdminVO(full.id(), full.activityCode(), full.versionNo(), full.status(),
                full.name(), full.type(), full.startAt(), full.endAt(), full.eligibleLevelCodes(), full.rulesText(),
                ownScopes, tiers, full.couponRule(), proposals, full.createdAt(), full.reviewedAt(),
                full.reviewReason(), full.agreementsComplete());
    }
}
