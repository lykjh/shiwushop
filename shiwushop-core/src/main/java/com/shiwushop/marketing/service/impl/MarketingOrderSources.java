package com.shiwushop.marketing.service.impl;

import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.ActivityContentHash;
import com.shiwushop.marketing.mapper.MarketingOrderSourceMapper;
import com.shiwushop.marketing.mapper.MarketingOrderSourceMapper.*;
import com.shiwushop.marketing.vo.MarketingOrderSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static java.math.BigDecimal.ZERO;

/** 读取和建立活动下单来源。先锁团或砍价记录，再锁参与记录。 */
@Component
@RequiredArgsConstructor
public class MarketingOrderSources {
    private final MarketingOrderSourceMapper sources;
    private final ActivityContentHash hash;
    private final Clock clock;

    MarketingOrderSource prepare(Long userId, String businessType, Long activitySkuId,
                                 int quantity, Long groupId, Long bargainId, String requestKey) {
        if (userId == null || activitySkuId == null || quantity <= 0 || requestKey == null
                || !requestKey.matches("[!-~]{1,64}"))
            throw new BusinessException(400, "活动下单参数不正确");
        if (businessType == null || !Set.of("FLASH", "GROUP", "BARGAIN", "POINTS").contains(businessType))
            throw new BusinessException(400, "活动下单类型不正确");
        if ((groupId != null && !"GROUP".equals(businessType))
                || (bargainId != null && !"BARGAIN".equals(businessType))
                || ("BARGAIN".equals(businessType) && bargainId == null)
                || (("GROUP".equals(businessType) || "BARGAIN".equals(businessType)) && quantity != 1))
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动来源与件数不符");
        var scope = sources.scope(activitySkuId);
        if (scope == null || !businessType.equals(scope.businessType())
                || !("POINTS".equals(businessType) ? "REDEEM" : "SALE").equals(scope.scopeRole()))
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动商品与业务类型不符");
        var now = LocalDateTime.now(clock);
        var digest = hash.hash(Arrays.asList("ACTIVITY_ORDER", businessType, activitySkuId,
                quantity, groupId, bargainId));
        var previous = sources.byRequest(userId, requestKey);
        if (previous != null && (!previous.activitySkuId().equals(activitySkuId)
                || previous.quantity() != quantity || !Arrays.equals(previous.requestHash(), digest)))
            throw conflict("IDEMPOTENCY_CONFLICT", "同一请求键对应不同活动来源");
        GroupRoot group = null;
        BargainRoot bargain = null;
        if ("GROUP".equals(businessType)) {
            Long rootId = groupId == null && previous != null ? previous.groupId() : groupId;
            group = lockGroup(rootId, activitySkuId, previous != null, now);
        }
        if ("BARGAIN".equals(businessType)) {
            bargain = lockBargain(bargainId, userId, activitySkuId, previous != null, now);
        }
        if (previous != null) return replay(previous, userId, requestKey, scope, group, bargain);
        if (!available(scope, now))
            throw conflict("ACTIVITY_NOT_AVAILABLE", "活动商品当前不可购买");
        if (bargain != null) return qualifiedSource(bargain, userId, scope);

        if ("GROUP".equals(businessType)) group = openOrJoin(group, scope, userId);
        LocalDateTime expires = scope.endAt();
        if (group != null && group.expiresAt().isBefore(expires)) expires = group.expiresAt();
        if ("FLASH".equals(businessType) && sources.lockFlashSku(activitySkuId) == null)
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动商品来源不存在");
        sources.insertParticipation(activitySkuId, userId, requestKey, digest, quantity,
                expires, group == null ? null : group.id());
        return source(sources.lockParticipation(sources.lastId()), scope, group, null);
    }

    private GroupRoot lockGroup(Long id, long sku, boolean replay, LocalDateTime now) {
        if (id == null && !replay) return null;
        var group = id == null ? null : sources.lockGroup(id);
        if (group == null || !group.activitySkuId().equals(sku))
            throw conflict("GROUP_NOT_READY", "拼团不可参与");
        if (!replay && (!"FORMING".equals(group.status()) || group.openedAt() == null || !group.expiresAt().isAfter(now)))
            throw conflict("GROUP_NOT_READY", "拼团不可参与");
        return group;
    }

    private BargainRoot lockBargain(long id, long user, long sku, boolean replay, LocalDateTime now) {
        var bargain = sources.lockBargain(id);
        if (bargain == null || !bargain.userId().equals(user) || !bargain.activitySkuId().equals(sku))
            throw conflict("BARGAIN_NOT_QUALIFIED", "砍价资格不可购买");
        if (!replay && (!"QUALIFIED".equals(bargain.status())
                || bargain.purchaseExpiresAt() == null || !bargain.purchaseExpiresAt().isAfter(now)))
            throw conflict("BARGAIN_NOT_QUALIFIED", "砍价资格不可购买");
        return bargain;
    }

    private MarketingOrderSource replay(Participation previous, long userId, String requestKey,
                                        Scope scope, GroupRoot group, BargainRoot bargain) {
        var locked = sources.lockParticipation(previous.id());
        if (locked == null || !locked.userId().equals(userId)
                || !locked.activitySkuId().equals(scope.activitySkuId())
                || (group != null && !Objects.equals(locked.groupId(), group.id()))
                || (bargain != null && !locked.id().equals(bargain.participationId())))
            throw conflict("IDEMPOTENCY_CONFLICT", "活动参与身份已变化");
        if (locked.orderId() != null && sources.replayOrder(locked.orderId(), userId, requestKey) == null)
            throw conflict("ACTIVITY_ALREADY_ORDERED", "活动参与已转为其他订单");
        return source(locked, scope, group, bargain);
    }

    private MarketingOrderSource qualifiedSource(BargainRoot bargain, long userId, Scope scope) {
        var participation = sources.lockParticipation(bargain.participationId());
        if (participation == null || !participation.userId().equals(userId)
                || !participation.activitySkuId().equals(scope.activitySkuId())
                || !"QUALIFIED".equals(participation.status()) || participation.orderId() != null)
            throw conflict("BARGAIN_NOT_QUALIFIED", "砍价参与身份不可转单");
        return source(participation, scope, null, bargain);
    }

    private GroupRoot openOrJoin(GroupRoot group, Scope scope, long userId) {
        if (scope.teamSize() == null || scope.participationSeconds() == null)
            throw conflict("ACTIVITY_SOURCE_INVALID", "拼团规则不完整");
        if (group == null) {
            sources.insertGroup(scope.activitySkuId(), userId, scope.teamSize(), scope.endAt());
            return sources.lockGroup(sources.lastId());
        }
        if (sources.groupMember(group.id(), userId) != null)
            throw conflict("GROUP_NOT_READY", "同一账号已参加该团");
        return group;
    }

    static boolean available(Scope scope, LocalDateTime now) {
        return scope != null && "RUNNING".equals(scope.status()) && !now.isBefore(scope.startAt())
                && now.isBefore(scope.endAt()) && "ON_SALE".equals(scope.productStatus())
                && "ACTIVE".equals(scope.skuStatus());
    }

    MarketingOrderSource lock(Long orderId) {
        var association = sources.association(orderId);
        if (association == null) return null;
        GroupRoot group = association.groupId() == null ? null
                : sources.lockGroup(association.groupId());
        BargainRoot bargain = association.bargainId() == null ? null
                : sources.lockBargain(association.bargainId());
        var participation = sources.lockParticipation(association.participationId());
        if (participation == null) throw new IllegalStateException("订单活动来源不存在");
        return source(participation, sources.scope(participation.activitySkuId()), group, bargain);
    }

    record Pending(Participation participation, Scope scope, MarketingOrderSource source) {}

    Pending pending(long participationId, long user) {
        var participation = sources.participation(participationId);
        if (participation == null || !participation.userId().equals(user)
                || participation.orderId() != null
                || !("RESERVED".equals(participation.status()) || "QUALIFIED".equals(participation.status())))
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动参与身份不可转单");
        var scope = sources.scope(participation.activitySkuId());
        if (scope == null)
            throw conflict("ACTIVITY_SOURCE_INVALID", "活动商品来源不存在");
        var group = participation.groupId() == null ? null : sources.group(participation.groupId());
        var bargain = "BARGAIN".equals(scope.businessType())
                ? sources.bargainForParticipation(participationId) : null;
        return new Pending(participation, scope, source(participation, scope, group, bargain));
    }

    private MarketingOrderSource source(Participation participation, Scope scope, GroupRoot group, BargainRoot bargain) {
        if (scope == null) throw new IllegalStateException("活动商品来源不存在");
        String type = scope.businessType();
        if ("BARGAIN".equals(type) && bargain == null)
            throw conflict("ACTIVITY_SOURCE_INVALID", "砍价来源不存在");
        BigDecimal cash = ZERO;
        long units = 0;
        if ("POINTS".equals(type)) {
            if (scope.pointCostUnits() == null) throw new IllegalStateException("积分兑换价格不存在");
            units = Math.multiplyExact(scope.pointCostUnits(), participation.quantity());
        } else {
            BigDecimal price = "BARGAIN".equals(type) ? bargain.currentAmount() : scope.activityPrice();
            if (price == null) throw new IllegalStateException("活动现金价格不存在");
            cash = price.multiply(BigDecimal.valueOf(participation.quantity()));
        }
        LocalDateTime expires = participation.expiresAt();
        if (group != null && group.expiresAt().isBefore(expires)) expires = group.expiresAt();
        if (bargain != null && bargain.purchaseExpiresAt() != null
                && bargain.purchaseExpiresAt().isBefore(expires)) expires = bargain.purchaseExpiresAt();
        return new MarketingOrderSource(participation.id(), scope.activityId(), scope.activitySkuId(),
                scope.shopId(), scope.productId(), scope.skuId(), participation.quantity(), cash, units,
                type, expires, participation.groupId(), bargain == null ? null : bargain.id());
    }

    private static BusinessException conflict(String reason, String message) {
        return new BusinessException(409, message, Map.of("reason", reason), null);
    }
}
