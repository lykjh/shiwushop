package com.shiwushop.member.service.impl;

import com.google.common.collect.Lists;
import com.shiwushop.common.BusinessException;
import com.shiwushop.member.mapper.MemberMapper;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper.SpendAllocation;
import com.shiwushop.member.model.MemberAccount;
import com.shiwushop.member.model.MemberPointEntry;
import com.shiwushop.member.model.MemberPointLot;
import com.shiwushop.member.service.MemberAccountService;
import com.shiwushop.member.service.MemberPointRedemptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 交易订单已创建且调用方持有订单锁时，按原批次扣兑与返还积分。 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class MemberPointRedemptionLedger implements MemberPointRedemptionService {

    /** 持久化会员账户、等级历史、成长账本、积分批次和奖励任务。 */
    private final MemberMapper mapper;
    /** 保存并追溯积分消费、返还、欠额和抵扣之间的分摊关系。 */
    private final MemberPointRedemptionMapper redemption;
    /** 查询和初始化会员账户，提供等级、成长值与积分明细。 */
    private final MemberAccountService accounts;
    /** 入账、退款和过期共用一处账本写入。 */
    private final MemberPointLedger points;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;

    @Override
    public long spend(long userId, long orderId, long units) {
        if (units <= 0)
            throw new IllegalArgumentException("兑换积分必须为正");
        var account = accounts.initializeAndLock(userId);
        String key = "POINTS:SPEND:" + orderId;
        var previous = mapper.pointEntry(key);
        if (previous != null) {
            if (!"SPEND".equals(previous.getEventKind()) || !previous.getUserId().equals(userId)
                    || !previous.getOrderId().equals(orderId)
                    || previous.getAvailableDelta() != -units)
                throw conflict("IDEMPOTENCY_CONFLICT", "同一订单对应不同积分兑换");
            return previous.getId();
        }
        var now = now();
        for (var lot : mapper.expiredLots(userId, now))
            points.expire(account, lot, null, now);
        if (account.getPointDebtUnits() != 0)
            throw conflict("POINTS_DEBT_OUTSTANDING", "积分欠额未清");
        if (account.getAvailablePointUnits() < units)
            throw conflict("POINTS_NOT_ENOUGH", "可用积分不足");
        var entry = new MemberPointEntry();
        entry.setUserId(userId);
        entry.setEventKind("SPEND");
        entry.setOperationKey(key);
        entry.setOrderId(orderId);
        entry.setAvailableDelta(-units);
        points.debit(account, entry, now);
        return entry.getId();
    }

    @Override
    public long returnSpent(long userId, long orderId, Long afterSaleCaseId, long units,
                            String returnKey, boolean platformFailure) {
        if (units <= 0)
            throw new IllegalArgumentException("返还积分必须为正");
        if (returnKey == null || !returnKey.matches("[!-~]{1,64}"))
            throw new IllegalArgumentException("返还请求键须为1至64位可见ASCII");
        var account = accounts.initializeAndLock(userId);
        String reason = platformFailure ? "PLATFORM_FAILURE" : "NORMAL_RETURN";
        String key = "POINTS:RETURN:" + orderId + ":" + returnKey;
        var previous = mapper.pointEntry(key);
        if (previous != null) {
            if (!"RELEASE".equals(previous.getEventKind()) || !previous.getUserId().equals(userId)
                    || !previous.getOrderId().equals(orderId)
                    || !java.util.Objects.equals(previous.getAfterSaleCaseId(), afterSaleCaseId)
                    || !reason.equals(previous.getReason())
                    || redemption.returnedUnits(previous.getId()) != units)
                throw conflict("IDEMPOTENCY_CONFLICT", "返还请求键对应不同兑换");
            return previous.getId();
        }
        var result = planReturn(userId, orderId, units);
        var lotIds = result.lotIds();
        if (result.getDebtCleared() > account.getPointDebtUnits())
            throw MemberPointLedger.provenanceConflict(lotIds.getFirst());

        var now = now();
        for (var batch : Lists.partition(lotIds, MemberPointLedger.BATCH_SIZE)) {
            var lots = redemption.lockLots(userId, batch);
            if (lots.size() != batch.size())
                throw MemberPointLedger.provenanceConflict(batch.getFirst());
            for (var lot : lots)
                result.restore(lot, now);
            points.updateLots(userId, lots);
        }

        var entry = new MemberPointEntry();
        entry.setUserId(userId);
        entry.setEventKind("RELEASE");
        entry.setOperationKey(key);
        entry.setOrderId(orderId);
        entry.setAfterSaleCaseId(afterSaleCaseId);
        entry.setReason(reason);
        entry.setAvailableDelta(result.getLive());
        entry.setDebtDelta(-result.getDebtCleared());
        points.record(account, entry);
        points.insertAllocations(entry.getId(), result.getAllocations());
        if (platformFailure && result.getExpired() > 0)
            compensate(account, entry, now, result.getExpired());
        return entry.getId();
    }

    private PointReturn planReturn(long userId, long orderId, long units) {
        var sourceKey = "POINTS:SPEND:" + orderId;
        var source = mapper.pointEntry(sourceKey);
        if (source == null || !"SPEND".equals(source.getEventKind()) || !source.getUserId().equals(userId)
                || !source.getOrderId().equals(orderId))
            throw conflict("POINT_REDEMPTION_NOT_FOUND", "兑换积分来源不存在");
        var spends = new ArrayList<SpendAllocation>();
        long remaining = units;
        for (var spend : redemption.spendAllocations(sourceKey)) {
            if (spend.returnedUnits() > spend.units())
                throw new IllegalStateException("兑换积分已返还数量超过原消费");
            if (remaining == 0 || spend.units() == spend.returnedUnits())
                continue;
            spends.add(spend);
            remaining -= Math.min(remaining, spend.units() - spend.returnedUnits());
        }
        if (remaining > 0)
            throw conflict("POINT_RETURN_EXCEEDS_SPEND", "返还积分超过尚未返还的兑换金额");

        var debts = PointDebt.bySpend(redemption, spends);
        var result = new PointReturn();
        for (var spend : spends) {
            long take = Math.min(units, spend.units() - spend.returnedUnits());
            result.add(spend, take, debts.getOrDefault(spend.id(), List.of()));
            units -= take;
        }
        return result;
    }

    private void compensate(MemberAccount account, MemberPointEntry returned, LocalDateTime now, long expired) {
        long userId = account.getUserId();
        String key = returned.getOperationKey() + ":COMP";
        long compOffset = Math.min(expired, account.getPointDebtUnits());
        var compensation = new MemberPointLot();
        compensation.setUserId(userId);
        compensation.setSourceKey(key);
        compensation.setIssuedUnits(expired);
        compensation.setAvailableUnits(expired - compOffset);
        compensation.setDebtOffsetUnits(compOffset);
        compensation.setEarnedAt(now);
        compensation.setExpiresAt(now.plusDays(30));
        compensation.setStatus(expired == compOffset ? "EXHAUSTED" : "ACTIVE");
        mapper.insertLot(compensation);
        var compEntry = new MemberPointEntry();
        compEntry.setUserId(userId);
        compEntry.setEventKind("COMPENSATE");
        compEntry.setOperationKey(key);
        compEntry.setOrderId(returned.getOrderId());
        compEntry.setAfterSaleCaseId(returned.getAfterSaleCaseId());
        compEntry.setReason("PLATFORM_FAILURE_EXPIRED_POINTS");
        compEntry.setAvailableDelta(expired - compOffset);
        compEntry.setDebtDelta(-compOffset);
        points.record(account, compEntry);
        if (expired > compOffset)
            mapper.allocate(compEntry.getId(), compensation.getId(), "COMPENSATE", expired - compOffset);
        if (compOffset > 0)
            points.allocateDebtOffset(userId, compEntry.getId(), compensation.getId(), compOffset,
                    Math.addExact(account.getPointDebtUnits(), compOffset));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(businessClock).truncatedTo(ChronoUnit.MILLIS);
    }

    private static BusinessException conflict(String reason, String message) {
        return new BusinessException(409, message, Map.of("reason", reason), null);
    }
}
