package com.shiwushop.marketing.dto;

import jakarta.validation.constraints.*;

/**
 * @param reason 营销活动此次处理或状态变化的原因
 */
public record ActivityReason(
    /** 本次业务操作的原因。 */
    @NotBlank @Size(max = 500) String reason
) {
}
