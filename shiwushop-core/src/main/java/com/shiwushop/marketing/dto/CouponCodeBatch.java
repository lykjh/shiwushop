package com.shiwushop.marketing.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param codes 本批次的兑换码记录
 */
public record CouponCodeBatch(
    /** 本次创建批次的兑换码列表。 */
    @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid Code> codes
) {
    /**
     * @param code 标识当前结果或业务类型的代码
     * @param codeKind 兑换码用途，PUBLIC 为公开码，SINGLE 为单次码
     * @param maxRedemptions 该兑换码允许成功兑换的总次数
     * @param expiresAt 该兑换码停止接受兑换的时间
     */
    public record Code(
        /** 待创建的兑换码明文；服务端仅持久化其摘要。 */
        @NotNull @Pattern(regexp = "[A-Za-z0-9-]{1,64}") String code,
        /** 兑换码类型：PUBLIC 公共码、SINGLE 单次码。 */
        @NotNull @Pattern(regexp = "PUBLIC|SINGLE") String codeKind,
        /** 最多允许兑换次数；SINGLE 单次码固定为 1。 */
        @NotNull @Positive @JsonDeserialize(using = JsonIntegerValue.class) Integer maxRedemptions,
        /** 有效截止时间。 */
        @NotNull OffsetDateTime expiresAt
    ) {
    }
}
