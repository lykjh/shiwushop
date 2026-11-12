package com.shiwushop.marketing.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * @param platformShareBp 平台承担比例，单位为基点，10000 基点为 100%
 * @param merchantBudgetAmount 商家为活动提供的预算金额
 * @param reason 营销活动此次处理或状态变化的原因
 */
public record ActivityAgreement(
    /** 平台承担比例，单位基点；10000 表示 100%。 */
    @NotNull @Min(0) @Max(10000) @JsonDeserialize(using = JsonIntegerValue.class) Integer platformShareBp,
    /** 商家同意承担的预算额度，单位元。 */
    @NotNull @DecimalMin("0") @Digits(integer = 16, fraction = 2) BigDecimal merchantBudgetAmount,
    /** 本次业务操作的原因。 */
    @NotBlank @Size(max = 500) String reason
) {
}
