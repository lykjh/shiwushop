package com.shiwushop.member.service;

import java.util.List;

/** 为维护任务提供会员初始化和过期积分处理。 */
public interface MemberMaintenanceService {
    /** 列出尚未初始化会员账户的用户 ID。 */
    List<Long> uninitializedUsers();

    /** 在账户锁下为指定用户初始化会员资料。 */
    void initialize(Long userId);

    /** 列出仍有可处理的到期积分批次的用户 ID。 */
    List<Long> usersWithExpiredPoints();

    /** 锁定指定账户，将已到期积分批次逐笔记账。 */
    void expirePoints(Long userId);
}
