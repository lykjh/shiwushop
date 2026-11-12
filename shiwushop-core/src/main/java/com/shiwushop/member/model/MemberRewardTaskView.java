package com.shiwushop.member.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * @param id 会员权益任务 ID
 * @param orderId 订单 ID
 * @param orderItemId 订单明细项 ID
 * @param rewardKind 积分、成长等会员权益的类型
 * @param status 会员权益任务当前的状态
 * @param eligibleAt 满足当前权益处理条件的最早时间
 * @param creditedGrowthAmount 已入账的成长值
 * @param creditedPointUnits 已入账的积分最小单位数
 * @param exclusionReason 该条记录被排除出处理范围的原因
 */
public record MemberRewardTaskView(
    /** 当前记录 ID。 */
    Long id,
    /** 关联订单 ID。 */
    Long orderId,
    /** 关联订单明细 ID。 */
    Long orderItemId,
    /** 权益类型：GROWTH 成长、POINTS 积分。 */
    String rewardKind,
    /** 权益任务状态，区分等待支付/收货/售后、待入账、已入账、排除及人工处理。 */
    String status,
    /** 满足处理条件的最早时间。 */
    LocalDateTime eligibleAt,
    /** 该权益已入账的成长金额，单位元。 */
    BigDecimal creditedGrowthAmount,
    /** 该权益已入账的积分最小单位数；100 单位为 1 积分。 */
    long creditedPointUnits,
    /** 权益不入账的原因代码。 */
    String exclusionReason
) {
}
