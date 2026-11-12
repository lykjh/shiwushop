package com.shiwushop.member.service;

import com.shiwushop.member.dto.RewardTaskCandidate;

import java.util.List;

/** 供管理员查询和重试权益任务，并为后台任务提供认领与释放操作。 */
public interface MemberTaskService {
    /** 由管理员按用户、订单和状态游标查询权益任务。 */
    com.shiwushop.member.vo.AdminRewardTaskPage adminTasks(Long actorId, Long userId, Long afterId, int size,
                                                           String kind, String status, Long orderId);

    /** 由管理员重排符合条件的权益任务并记录审计。 */
    com.shiwushop.member.vo.TaskRetryResult retry(Long actorId, Long taskId, String reason);

    /** 列出当前待处理的会员权益任务。 */
    List<RewardTaskCandidate> pending();

    /** 令牌区分本次认领与过期租约，后续处理必须核对同一令牌。 */
    boolean claim(Long taskId, String token);

    /** 按认领令牌和租约判断当前任务是否仍归本次执行。 */
    boolean ownsClaim(Long taskId, String token);

    /** 结果写回受认领令牌约束，避免旧工作者覆盖接管后的任务。 */
    void release(Long taskId, String token, String errorCode);
}
