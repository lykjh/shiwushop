package com.shiwushop.member.service.impl;

import com.google.common.collect.Lists;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper.DebtOffset;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper.DebtSource;
import com.shiwushop.member.mapper.MemberPointRedemptionMapper.SpendAllocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.shiwushop.member.service.impl.MemberPointLedger.provenanceConflict;
import static java.util.stream.Collectors.groupingBy;

/** 原消费中已转成欠额、尚未通过取消兑换归还的部分，包括被后续批次抵扣的部分。 */
record PointDebt(long id, long direct, long remaining, List<DebtOffset> offsets) {
    static Map<Long, List<PointDebt>> bySpend(MemberPointRedemptionMapper mapper, List<SpendAllocation> spends) {
        var debts = Lists.partition(spends.stream().map(SpendAllocation::id).toList(), 500).stream()
                .flatMap(ids -> mapper.debtSources(ids).stream()).toList();
        if (debts.isEmpty())
            return Map.of();

        var offsets = Lists.partition(debts.stream().map(DebtSource::id).toList(), 500).stream()
                .flatMap(ids -> mapper.debtOffsets(ids).stream()).collect(groupingBy(DebtOffset::debtId));
        var lots = new HashMap<Long, Long>();
        for (var spend : spends)
            lots.put(spend.id(), spend.lotId());
        var result = new HashMap<Long, List<PointDebt>>();
        for (var debt : debts) {
            if (!debt.lotId().equals(lots.get(debt.originalId())))
                throw provenanceConflict(debt.lotId());
            var balance = balance(debt, offsets.getOrDefault(debt.id(), List.of()));
            result.computeIfAbsent(debt.originalId(), ignored -> new ArrayList<>()).add(balance);
        }
        return result;
    }

    private static PointDebt balance(DebtSource debt, List<DebtOffset> offsets) {
        long netOffsets = 0;
        long restored = 0;
        for (var offset : offsets) {
            if (offset.available() < 0)
                throw provenanceConflict(offset.lotId());
            netOffsets = Math.addExact(netOffsets, offset.units() - offset.reversedUnits());
            restored = Math.addExact(restored, offset.repaidUnits());
        }
        long direct = debt.units() - netOffsets - debt.repaidUnits();
        if (direct < 0 || netOffsets != debt.offsetUnits())
            throw provenanceConflict(debt.lotId());
        return new PointDebt(debt.id(), direct, debt.units() - debt.repaidUnits() - restored, offsets);
    }

    static long spent(SpendAllocation spend, List<PointDebt> debts) {
        long spent = spend.units() - spend.returnedUnits();
        for (var debt : debts)
            spent = Math.subtractExact(spent, debt.remaining());
        if (spent < 0)
            throw provenanceConflict(spend.lotId());
        return spent;
    }
}
