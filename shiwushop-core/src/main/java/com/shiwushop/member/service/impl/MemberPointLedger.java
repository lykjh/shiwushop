package com.shiwushop.member.service.impl;

import com.google.common.collect.Lists;
import com.shiwushop.common.BusinessException;
import com.shiwushop.member.mapper.MemberMapper;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper.Allocation;
import com.shiwushop.member.model.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 入账、退款和过期共用一处账本写入；调用方已经持有账户锁。 */
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class MemberPointLedger {
    static final int BATCH_SIZE = 200;

    /** 持久化会员账户、等级历史、成长账本、积分批次和奖励任务。 */
    private final MemberMapper mapper;
    /** 保存并追溯积分消费、返还、欠额和抵扣之间的分摊关系。 */
    private final MemberPointRedemptionMapper redemption;

    /** 账户锁下按欠额来源ID分配，旧的无来源欠额交人工核对。 */
    public void allocateDebtOffset(long userId, long entryId, long lotId, long units, long expectedDebtBefore) {
        var sources = new ArrayList<Source>();
        for (var debt : redemption.accountDebts(userId)) {
            long open = debt.units() - debt.offsetUnits() - debt.repaidUnits();
            if (open > 0 && debt.originalId() == null)
                throw provenanceConflict(lotId);
            sources.add(new Source(debt.id(), open));
        }
        allocate(entryId, lotId, "DEBT_OFFSET", units, expectedDebtBefore, sources);
    }

    /** 退款只把仍未返还、未冲回的原消费分配转成对应来源欠额。 */
    public void allocateDebtCreate(long entryId, long lotId, long units, long expectedSpentBefore) {
        var spends = redemption.lotSpends(lotId);
        var debts = PointDebt.bySpend(redemption, spends);
        var sources = spends.stream().map(spend -> new Source(spend.id(),
                PointDebt.spent(spend, debts.getOrDefault(spend.id(), List.of())))).toList();
        allocate(entryId, lotId, "DEBT_CREATE", units, expectedSpentBefore, sources);
    }

    /** 后续批次自身退款时撤销其抵债分配，使原欠额重新可追溯地开放。 */
    public void reverseDebtOffsets(long entryId, long lotId, long units, long expectedOffsetBefore) {
        var sources = redemption.lotDebtOffsets(lotId).stream()
                .map(offset -> new Source(offset.id(), offset.available())).toList();
        allocate(entryId, lotId, "REVERSE", units, expectedOffsetBefore, sources);
    }

    private record Source(long id, long open) {
    }

    /** 核对所有来源后再按分配 ID 顺序入账，避免先写一部分再发现总额不符。 */
    private void allocate(long entryId, long lotId, String kind, long units, long expected, List<Source> sources) {
        long total = 0;
        for (var source : sources) {
            if (source.open() < 0)
                throw provenanceConflict(lotId);
            total = Math.addExact(total, source.open());
        }
        if (total != expected || units > total || units < 0)
            throw provenanceConflict(lotId);
        var allocations = new ArrayList<Allocation>();
        for (var source : sources) {
            if (units == 0)
                break;
            long take = Math.min(units, source.open());
            if (take == 0)
                continue;
            allocations.add(new Allocation(lotId, source.id(), kind, allocations.size() + 1, take));
            units -= take;
        }
        insertAllocations(entryId, allocations);
    }

    /** 账户已经加锁并结清到期批次。按到期日、批次 ID 扣减，区分兑换消费和人工冲回。 */
    void debit(MemberAccount account, MemberPointEntry entry, LocalDateTime now) {
        long remaining = Math.negateExact(entry.getAvailableDelta());
        var changed = new ArrayList<MemberPointLot>();
        var allocations = new ArrayList<Allocation>();
        for (var lot : mapper.availableLots(account.getUserId(), now)) {
            long take = Math.min(remaining, lot.getAvailableUnits());
            if (take == 0)
                continue;
            lot.setAvailableUnits(lot.getAvailableUnits() - take);
            switch (entry.getEventKind()) {
                case "SPEND" -> lot.setSpentUnits(Math.addExact(lot.getSpentUnits(), take));
                case "ADJUST" -> lot.setReversedUnits(Math.addExact(lot.getReversedUnits(), take));
                default -> throw new IllegalArgumentException("未知积分扣减事件");
            }
            if (lot.getAvailableUnits() == 0 && lot.getHeldUnits() == 0)
                lot.setStatus("EXHAUSTED");
            changed.add(lot);
            allocations.add(new Allocation(lot.getId(), null, entry.getEventKind(), 0, take));
            remaining -= take;
            if (remaining == 0)
                break;
        }
        if (remaining != 0)
            throw new IllegalStateException("账户可用积分与来源批次不一致");
        record(account, entry);
        for (var batch : Lists.partition(changed, BATCH_SIZE))
            updateLots(account.getUserId(), batch);
        insertAllocations(entry.getId(), allocations);
    }

    void updateLots(long userId, List<MemberPointLot> lots) {
        if (redemption.updateLots(userId, lots) != lots.size())
            throw provenanceConflict(lots.getFirst().getId());
    }

    void insertAllocations(long entryId, List<Allocation> rows) {
        for (var batch : Lists.partition(rows, BATCH_SIZE)) {
            if (redemption.insertAllocations(entryId, batch) != batch.size())
                throw new IllegalStateException("积分来源分摊未完整入账");
        }
    }

    static BusinessException provenanceConflict(long lotId) {
        return new BusinessException(409, "积分来源无法核对，需人工处理",
                Map.of("reason", "POINT_PROVENANCE_REQUIRES_REVIEW", "lotId", lotId), null);
    }

    public MemberPointEntry change(MemberAccount account, String kind, String key, Long orderId,
                                   Long caseId, long availableDelta, long debtDelta) {
        var entry = new MemberPointEntry();
        entry.setUserId(account.getUserId());
        entry.setEventKind(kind);
        entry.setOperationKey(key);
        entry.setOrderId(orderId);
        entry.setAfterSaleCaseId(caseId);
        entry.setAvailableDelta(availableDelta);
        entry.setDebtDelta(debtDelta);
        record(account, entry);
        return entry;
    }

    public void record(MemberAccount account, MemberPointEntry entry) {
        account.setAvailablePointUnits(Math.addExact(account.getAvailablePointUnits(), entry.getAvailableDelta()));
        account.setPointDebtUnits(Math.addExact(account.getPointDebtUnits(), entry.getDebtDelta()));
        entry.setAvailableAfter(account.getAvailablePointUnits());
        entry.setHeldAfter(account.getHeldPointUnits());
        entry.setDebtAfter(account.getPointDebtUnits());
        mapper.insertPointEntry(entry);
        mapper.updateAccount(account, 1);
    }

    public void expire(MemberAccount account, MemberPointLot lot, Long orderId, LocalDateTime now) {
        if (now.isBefore(lot.getExpiresAt()) || lot.getAvailableUnits() == 0)
            return;
        long units = lot.getAvailableUnits();
        lot.setExpiredUnits(Math.addExact(lot.getExpiredUnits(), units));
        lot.setAvailableUnits(0);
        lot.setStatus(lot.getHeldUnits() == 0 ? "EXPIRED" : "ACTIVE");
        mapper.updateLot(lot);
        var entry = change(account, "EXPIRE", "EXPIRE:" + lot.getId() + ":" + lot.getExpiredUnits(), orderId, null,
                -units, 0);
        mapper.allocate(entry.getId(), lot.getId(), "EXPIRE", units);
    }
}
