package com.shiwushop.member.vo;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.time.OffsetDateTime;

/**
 * @param task 关联的待办或后台处理任务
 * @param userId 用户 ID
 * @param ruleVersion 执行本条记录时采用的规则版本
 * @param nextAttemptAt 任务允许进行下一次尝试的时间
 * @param lastErrorCode 上一次执行失败的错误代码
 */
public record AdminRewardTaskVO(
    /** 会员权益任务详情。 */
    @JsonUnwrapped MemberRewardTaskVO task,
    /** 所属用户 ID。 */
    Long userId,
    /** 权益或超时任务采用的规则版本。 */
    int ruleVersion,
    /** 任务允许再次尝试的时间。 */
    OffsetDateTime nextAttemptAt,
    /** 任务最近一次处理失败的错误代码。 */
    String lastErrorCode
) {
}
