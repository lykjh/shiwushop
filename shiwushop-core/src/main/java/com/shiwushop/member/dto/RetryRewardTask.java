package com.shiwushop.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param reason 会员权益任务此次处理或状态变化的原因
 */
public record RetryRewardTask(
    /** 本次业务操作的原因。 */
    @NotBlank @Size(max = 500) String reason
) {
}
