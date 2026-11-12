package com.shiwushop.member.dto;

/**
 * @param taskId 待处理任务 ID
 * @param orderId 订单 ID
 */
public record RewardTaskCandidate(
    /** 会员权益处理任务 ID。 */
    Long taskId,
    /** 关联订单 ID。 */
    Long orderId
) {
}
