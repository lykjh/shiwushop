package com.shiwushop.marketing.dto;

import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * @param userId 用户 ID
 * @param count 符合当前查询或处理条件的记录数量
 * @param reason 本次操作、拒绝或状态变化的业务原因
 * @param evidenceRef 人工核对所用的凭据引用
 */
public record CompensationGrant(
    /** 所属用户 ID。 */
    @NotNull @Positive @JsonDeserialize(using = JsonLongValue.class) Long userId,
    /** 本次发券张数。 */
    @NotNull @Min(1) @Max(100) @JsonDeserialize(using = JsonIntegerValue.class) Integer count,
    /** 本次业务操作的原因。 */
    @NotBlank @Size(max = 500) String reason,
    /** 操作凭据引用。 */
    @NotBlank @Size(max = 500) String evidenceRef
) {
}
