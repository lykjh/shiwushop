package com.shiwushop.marketing.dto;

import jakarta.validation.constraints.*;

/**
 * @param decision 审核决定或要求执行的处理动作
 * @param reason 营销活动此次处理或状态变化的原因
 */
public record ActivityDecision(
    /** APPROVE 批准活动，REJECT 驳回活动。 */
    @NotNull @Pattern(regexp = "APPROVE|REJECT") String decision,
    /** 本次业务操作的原因。 */
    @NotBlank @Size(max = 500) String reason
) {
}
