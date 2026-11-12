package com.shiwushop.marketing.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * @param id 活动预算 ID
 * @param activityId 营销活动 ID
 * @param party 费用或预算的承担方
 * @param shopId 店铺 ID
 * @param budgetAmount 活动承担方的预算金额，单位为元
 * @param heldAmount 当前已预占的预算金额，单位为元
 * @param spentAmount 预算已实际支出的金额，单位为元
 * @param platformShareBp 平台承担比例，单位为基点，10000 基点为 100%
 * @param agreedAt 商家确认协议的时间
 * @param version 记录当前的并发控制版本
 */
public record MarketingBudget(
    /** 营销预算 ID。 */
    Long id,
    /** 关联营销活动 ID。 */
    Long activityId,
    /** 预算承担方：PLATFORM 平台、MERCHANT 商家。 */
    String party,
    /** 商家承担方店铺 ID；PLATFORM 预算为空。 */
    Long shopId,
    /** 预算总额度，单位元。 */
    BigDecimal budgetAmount,
    /** 当前已占用、尚未转支出的预算金额，单位元。 */
    BigDecimal heldAmount,
    /** 当前已转为支出的预算金额，单位元。 */
    BigDecimal spentAmount,
    /** 商家协议中的平台承担基点数；平台预算行为空，10000 表示 100%。 */
    Integer platformShareBp,
    /** 预算承担协议确认时间。 */
    LocalDateTime agreedAt,
    /** 并发更新版本号。 */
    Long version
) {
}
