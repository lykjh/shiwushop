package com.shiwushop.member.vo;

import java.time.OffsetDateTime;

/**
 * @param taskId 待处理任务 ID
 * @param state 业务记录当前的状态
 * @param nextAttemptAt 任务允许进行下一次尝试的时间
 */
public record TaskRetryResult(
    /** 会员权益处理任务 ID。 */
    Long taskId,
    /** 权益任务重新排队后的状态。 */
    String state,
    /** 任务允许再次尝试的时间。 */
    OffsetDateTime nextAttemptAt
) {
}
