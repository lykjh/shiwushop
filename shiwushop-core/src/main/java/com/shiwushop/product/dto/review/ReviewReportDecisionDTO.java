package com.shiwushop.product.dto.review;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * @param decision 审核决定或要求执行的处理动作
 * @param reason 商品评价此次处理或状态变化的原因
 */
public record ReviewReportDecisionDTO(
    /** KEEP 保留评价，HIDE 隐藏评价。 */
    @NotBlank @Pattern(regexp = "KEEP|HIDE") String decision,
    /** 本次业务操作的原因。 */
    @NotBlank @CodePointLength(max = 500) String reason
) {
    public ReviewReportDecisionDTO {
        if (reason != null)
            reason = reason.strip();
    }
}
