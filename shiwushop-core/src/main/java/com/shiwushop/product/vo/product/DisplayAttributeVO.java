package com.shiwushop.product.vo.product;

/**
 * @param key 当前记录的键或幂等标识
 * @param value 当前项目的具体取值
 * @param position 在当前列表或展示区域中的排序位置
 */
public record DisplayAttributeVO(
    /** 展示属性名称。 */
    String key,
    /** 展示属性值。 */
    String value,
    /** 展示顺序。 */
    int position
) {
}
