package com.shiwushop.member.service.impl;

import com.shiwushop.member.mapper.MemberMapper;
import com.shiwushop.member.model.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class MemberGrowthLedger {
    /** 持久化会员账户、等级历史、成长账本、积分批次和奖励任务。 */
    private final MemberMapper mapper;

    /** 先按业务顺序逐笔计算余额和等级，再落库，保留同一订单中途跨档的历史。 */
    public void record(MemberAccount account, List<MemberGrowthEntry> entries, LocalDateTime now) {
        if (entries.isEmpty())
            return;
        var levels = mapper.levels();
        var transitions = new ArrayList<String>();
        for (MemberGrowthEntry entry : entries) {
            entry.setOldLevelCode(account.getLevelCode());
            account.setGrowthAmount(account.getGrowthAmount().add(entry.getDeltaAmount()));
            account.setLevelCode(MemberRewardPolicy.levelFor(account.getGrowthAmount(), levels));
            entry.setBalanceAfter(account.getGrowthAmount());
            entry.setNewLevelCode(account.getLevelCode());
            if (!entry.getOldLevelCode().equals(entry.getNewLevelCode()))
                transitions.add(entry.getOperationKey());
        }
        if (mapper.insertGrowthEntries(entries) != entries.size()
                || mapper.updateAccount(account, entries.size()) != 1)
            throw new IllegalStateException("成长流水或账户写入不完整");
        if (!transitions.isEmpty() && mapper.levelChanges(transitions, now) != transitions.size())
            throw new IllegalStateException("等级变更历史写入不完整");
    }
}
