package com.shiwushop.product.dto.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * @param items 当前返回的明细列表
 */
public record ProductDisplayAttributesDTO(
    /** 当前对象的明细列表。 */
    @NotNull @Size(max = 20) List<@Valid Item> items
) {
    /**
     * @param key 当前记录的键或幂等标识
     * @param value 当前项目的具体取值
     * @param position 在当前列表或展示区域中的排序位置
     */
    public record Item(
        /** 展示属性名称。 */
        @NotBlank @Size(max = 40) String key,
        /** 展示属性值。 */
        @NotBlank @Size(max = 200) String value,
        /** 展示顺序，范围 0 至 19。 */
        @Min(0) @Max(19) int position
    ) {
    }
}
