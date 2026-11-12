package com.shiwushop.marketing.vo;

import com.shiwushop.marketing.model.MarketingBudgetEntry;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * @param id 活动预算 ID
 * @param budgetId 活动预算 ID
 * @param eventKind 流水或任务事件的业务类型
 * @param heldDelta 本次操作导致的占用余额变化量
 * @param spentDelta 本次操作引起的已支出金额变化量
 * @param heldAfter 本次操作后的占用余额
 * @param spentAfter 本次处理后累计已支出的余额
 * @param orderId 订单 ID
 * @param afterSaleCaseId 售后申请 ID
 * @param createdAt 记录的创建时间
 * @param reason 活动预算此次处理或状态变化的原因
 * @param budgetDeltaAmount 本次预算额度调整的金额变化量
 * @param budgetAfter 调整后的预算额度
 * @param actorUserId 执行该操作的用户 ID
 * @param evidenceRef 人工核对所用的凭据引用
 */
public record BudgetEntryVO(
    /** 当前记录 ID。 */
    Long id,
    /** 营销预算 ID。 */
    Long budgetId,
    /** 账本事件类型。 */
    String eventKind,
    /** 本次占用余额变化量，单位元。 */
    BigDecimal heldDelta,
    /** 本次预算支出增减金额，单位元。 */
    BigDecimal spentDelta,
    /** 本次记账后的占用余额，单位元。 */
    BigDecimal heldAfter,
    /** 本次记账后的预算已支出金额，单位元。 */
    BigDecimal spentAfter,
    /** 关联订单 ID。 */
    Long orderId,
    /** 关联售后单 ID。 */
    Long afterSaleCaseId,
    /** 记录创建时间。 */
    OffsetDateTime createdAt,
    /** 本次业务操作的原因。 */
    String reason,
    /** 本次预算总额度的增减金额，单位元。 */
    BigDecimal budgetDeltaAmount,
    /** 本次操作后的预算总额度，单位元。 */
    BigDecimal budgetAfter,
    /** 本次操作人用户 ID。 */
    Long actorUserId,
    /** 操作凭据引用。 */
    String evidenceRef
) {
    public static BudgetEntryVO from(MarketingBudgetEntry entry) {
        return new BudgetEntryVO(entry.getId(), entry.getBudgetId(), entry.getEventKind(), entry.getHeldDelta(),
                entry.getSpentDelta(), entry.getHeldAfter(), entry.getSpentAfter(), entry.getOrderId(),
                entry.getAfterSaleCaseId(),
                entry.getCreatedAt().atOffset(ZoneOffset.ofHours(8)), entry.getReason(), entry.getBudgetDeltaAmount(),
                entry.getBudgetAfter(), entry.getActorUserId(), entry.getEvidenceReference());
    }
}
