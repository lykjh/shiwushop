package com.shiwushop.member.service.impl;

import com.shiwushop.member.mapper.MemberPointRedemptionMapper.Allocation;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper.SpendAllocation;
import com.shiwushop.member.model.MemberPointLot;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.shiwushop.member.service.impl.MemberPointLedger.provenanceConflict;

/** 一次兑换退回的分配结果。同一批次只改一次余额，来源流水仍逐笔保留。 */
final class PointReturn {
    private static final class LotChange {
        long spent;
        long offset;
        int returns;
        int repayments;
    }

    private final Map<Long, LotChange> changes = new HashMap<>();
    @Getter private final List<Allocation> allocations = new ArrayList<>();
    @Getter private long debtCleared;
    @Getter private long live;
    @Getter private long expired;

    void add(SpendAllocation spend, long take, List<PointDebt> debts) {
        // 欠额必须能对应到尚未返还的消费。即使本次只退一部分，也要核对完整的来源。
        PointDebt.spent(spend, debts);
        long fromSpent = take;
        for (var debt : debts) {
            if (fromSpent == 0)
                break;
            long part = Math.min(fromSpent, debt.remaining());
            repay(spend.lotId(), debt, part);
            fromSpent -= part;
        }
        var change = change(spend.lotId());
        change.spent = Math.addExact(change.spent, fromSpent);
        allocations.add(new Allocation(spend.lotId(), spend.id(), "RETURN", ++change.returns, take));
    }

    private void repay(long lotId, PointDebt debt, long units) {
        long direct = Math.min(units, debt.direct());
        if (direct > 0) {
            debtCleared = Math.addExact(debtCleared, direct);
            allocations.add(new Allocation(lotId, debt.id(), "DEBT_REPAY", ++change(lotId).repayments, direct));
        }
        long restore = units - direct;
        for (var offset : debt.offsets()) {
            if (restore == 0)
                break;
            long amount = Math.min(restore, offset.available());
            if (amount == 0)
                continue;
            var change = change(offset.lotId());
            change.offset = Math.addExact(change.offset, amount);
            allocations.add(new Allocation(offset.lotId(), offset.id(), "DEBT_REPAY", ++change.repayments, amount));
            restore -= amount;
        }
        if (restore != 0)
            throw provenanceConflict(lotId);
    }

    private LotChange change(long lotId) {
        return changes.computeIfAbsent(lotId, ignored -> new LotChange());
    }

    List<Long> lotIds() {
        return changes.keySet().stream().sorted().toList();
    }

    void restore(MemberPointLot lot, LocalDateTime now) {
        var change = changes.get(lot.getId());
        if (change == null || lot.getSpentUnits() < change.spent || lot.getDebtOffsetUnits() < change.offset)
            throw provenanceConflict(lot.getId());
        lot.setSpentUnits(lot.getSpentUnits() - change.spent);
        lot.setDebtOffsetUnits(lot.getDebtOffsetUnits() - change.offset);
        long units = Math.addExact(change.spent, change.offset);
        boolean active = now.isBefore(lot.getExpiresAt());
        if (active) {
            lot.setAvailableUnits(Math.addExact(lot.getAvailableUnits(), units));
            live = Math.addExact(live, units);
        } else {
            lot.setExpiredUnits(Math.addExact(lot.getExpiredUnits(), units));
            // 平台原因只补偿原消费过期的积分。后续抵扣批次保留自己的有效期。
            expired = Math.addExact(expired, change.spent);
        }
        boolean empty = lot.getAvailableUnits() == 0 && lot.getHeldUnits() == 0;
        lot.setStatus(empty ? (active ? "EXHAUSTED" : "EXPIRED") : "ACTIVE");
    }
}
