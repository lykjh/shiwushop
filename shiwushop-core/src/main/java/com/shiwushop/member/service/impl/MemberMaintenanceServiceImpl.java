package com.shiwushop.member.service.impl;

import com.shiwushop.member.mapper.MemberMapper;
import com.shiwushop.member.service.MemberAccountService;
import com.shiwushop.member.service.MemberMaintenanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MemberMaintenanceServiceImpl implements MemberMaintenanceService {
    /** 持久化会员账户、等级历史、成长账本、积分批次和奖励任务。 */
    private final MemberMapper mapper;
    /** 查询和初始化会员账户，提供等级、成长值与积分明细。 */
    private final MemberAccountService accounts;
    /** 入账、退款和过期共用一处账本写入。 */
    private final MemberPointLedger points;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;

    public List<Long> uninitializedUsers() {
        return mapper.uninitializedUsers();
    }

    @Transactional(timeout = 20)
    public void initialize(Long userId) {
        accounts.initializeAndLock(userId);
    }

    public List<Long> usersWithExpiredPoints() {
        return mapper.usersWithExpiredPoints(LocalDateTime.now(businessClock));
    }

    @Transactional(timeout = 20)
    public void expirePoints(Long userId) {
        var account = accounts.initializeAndLock(userId);
        var now = LocalDateTime.now(businessClock);
        for (var lot : mapper.expiredLots(userId, now))
            points.expire(account, lot, null, now);
    }
}
