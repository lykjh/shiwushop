package com.shiwushop.member.vo;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.shiwushop.member.model.MemberGrowthEntry;

/**
 * @param id 成长流水 ID
 * @param eventKind 流水或任务事件的业务类型
 * @param orderItemId 订单明细项 ID
 * @param afterSaleCaseId 售后申请 ID
 * @param deltaAmount 本次调整的金额或成长值变化量
 * @param balanceAfter 本次操作后的余额
 * @param oldLevelCode 调整前的会员等级代码
 * @param newLevelCode 调整后的会员等级代码
 * @param createdAt 记录的创建时间
 * @param reason 成长流水此次处理或状态变化的原因
 */
public record MemberGrowthEntryVO(
    /** 成长账本流水 ID。 */
    Long id,
    /** 账本事件类型。 */
    String eventKind,
    /** 关联订单明细 ID。 */
    Long orderItemId,
    /** 关联售后单 ID。 */
    Long afterSaleCaseId,
    /** 本次调整的金额，正数增加、负数扣减，单位元。 */
    BigDecimal deltaAmount,
    /** 本次变动后的余额，单位元。 */
    BigDecimal balanceAfter,
    /** 变动前会员等级代码。 */
    String oldLevelCode,
    /** 变动后会员等级代码。 */
    String newLevelCode,
    /** 记录创建时间。 */
    OffsetDateTime createdAt,
    /** 本次业务操作的原因。 */
    String reason
) {
    public static MemberGrowthEntryVO from(MemberGrowthEntry entry) {
        return new MemberGrowthEntryVO(entry.getId(), entry.getEventKind(), entry.getOrderItemId(),
                entry.getAfterSaleCaseId(),
                entry.getDeltaAmount(), entry.getBalanceAfter(), entry.getOldLevelCode(), entry.getNewLevelCode(),
                entry.getCreatedAt().atOffset(ZoneOffset.ofHours(8)), entry.getReason());
    }
}
