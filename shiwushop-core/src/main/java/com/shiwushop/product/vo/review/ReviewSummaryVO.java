package com.shiwushop.product.vo.review;

import java.math.BigDecimal;

/**
 * @param reviewCount 计入商品评分汇总的评价条数
 * @param averageRating 已计入汇总的公开评价平均分
 */
public record ReviewSummaryVO(
    /** 已纳入汇总的评价条数。 */
    long reviewCount,
    /** 商品平均评分。 */
    BigDecimal averageRating
) {
}
