package com.shiwushop.product.search;

import java.math.BigDecimal;

/**
 * @param q 商品搜索关键词
 * @param categoryId 商品分类 ID
 * @param brandId 品牌 ID
 * @param shopId 店铺 ID
 * @param minPrice 筛选商品时允许的最低价格
 * @param maxPrice 筛选商品时允许的最高价格
 * @param size 每页最多返回的记录数
 */
public record DiscoveryQuery(
    /** 搜索关键词。 */
    String q,
    /** 分类 ID。 */
    Long categoryId,
    /** 品牌 ID。 */
    Long brandId,
    /** 所属店铺 ID。 */
    Long shopId,
    /** 价格筛选下限，单位元。 */
    BigDecimal minPrice,
    /** 价格筛选上限，单位元。 */
    BigDecimal maxPrice,
    /** 每页请求条数。 */
    int size
) {
}
