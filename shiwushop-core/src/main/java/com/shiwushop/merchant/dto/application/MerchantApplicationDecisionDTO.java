package com.shiwushop.merchant.dto.application;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * @param version 记录当前的并发控制版本
 * @param approved 审批是否通过
 * @param reason 商家入驻申请此次处理或状态变化的原因
 */
public record MerchantApplicationDecisionDTO(
    /** 并发更新版本号。 */
    @NotNull @Positive Long version,
    /** 是否审核通过。 */
    @NotNull Boolean approved,
    /** 本次业务操作的原因。 */
    @Size(max = 500) String reason
) {
}
