package com.shiwushop.member.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/**
 * @param deltaAmount 本次调整的金额或成长值变化量
 * @param sourceEntryId 当前变更引用的来源账本流水 ID
 * @param reason 本次操作、拒绝或状态变化的业务原因
 * @param evidenceRef 人工核对所用的凭据引用
 */
public record GrowthAdjustment(
    /** 本次调整的金额，正数增加、负数扣减，单位元。 */
    @NotNull @Digits(integer = 16, fraction = 2) BigDecimal deltaAmount,
    /** 负向成长调整必须关联原入账流水；正向调整不填。 */
    @Positive Long sourceEntryId,
    /** 本次业务操作的原因。 */
    @NotBlank @Size(max = 500) String reason,
    /** 操作凭据引用。 */
    @NotBlank @Size(max = 500) String evidenceRef
) {
}
