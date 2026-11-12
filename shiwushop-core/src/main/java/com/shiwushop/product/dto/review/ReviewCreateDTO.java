package com.shiwushop.product.dto.review;

import java.util.List;

import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * @param rating 用户对商品给出的评分
 * @param content 用户提交或系统展示的正文内容
 * @param imageMediaIds 关联图片的媒体 ID 列表
 */
public record ReviewCreateDTO(
    /** 商品评价星级。 */
    @NotNull @Min(1) @Max(5) Integer rating,
    /** 评价正文。 */
    @NotBlank @CodePointLength(max = 2000) String content,
    /** 图片媒体 ID 列表。 */
    @Size(max = 9) List<@NotNull @Positive Long> imageMediaIds
) {
    // 先规范化再校验，保留原有按去除首尾空白后内容计算长度的行为。
    public ReviewCreateDTO {
        if (content != null)
            content = content.strip();
    }
}
