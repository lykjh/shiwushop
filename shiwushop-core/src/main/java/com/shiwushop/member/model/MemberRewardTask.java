package com.shiwushop.member.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * @param id 会员权益任务 ID
 * @param userId 用户 ID
 * @param orderItemId 订单明细项 ID
 * @param rewardKind 积分、成长等会员权益的类型
 * @param status 会员权益任务当前的状态
 * @param creditedGrowthAmount 已入账的成长值
 * @param creditedPointUnits 已入账的积分最小单位数
 * @param eligibleAt 满足当前权益处理条件的最早时间
 */
public record MemberRewardTask(
    /** 权益处理任务 ID。 */
    Long id,
    /** 所属用户 ID。 */
    Long userId,
    /** 关联订单明细 ID。 */
    Long orderItemId,
    /** 权益类型：GROWTH 成长、POINTS 积分。 */
    String rewardKind,
    /** 权益任务状态，区分等待支付/收货/售后、待入账、已入账、排除及人工处理。 */
    String status,
    /** 该权益已入账的成长金额，单位元。 */
    BigDecimal creditedGrowthAmount,
    /** 该权益已入账的积分最小单位数；100 单位为 1 积分。 */
    long creditedPointUnits,
    /** 满足处理条件的最早时间。 */
    LocalDateTime eligibleAt
) {
}
