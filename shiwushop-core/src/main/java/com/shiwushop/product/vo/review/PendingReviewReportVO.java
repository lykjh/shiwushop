package com.shiwushop.product.vo.review;

import java.time.LocalDateTime;

/**
 * @param id 商品评价 ID
 * @param reviewId 商品评价 ID
 * @param rating 用户对商品给出的评分
 * @param content 用户提交或系统展示的正文内容
 * @param followUp 买家的追评内容
 * @param reason 商品评价此次处理或状态变化的原因
 * @param createdAt 记录的创建时间
 */
public record PendingReviewReportVO(
    /** 当前记录 ID。 */
    Long id,
    /** 关联商品评价 ID。 */
    Long reviewId,
    /** 商品评价星级。 */
    Integer rating,
    /** 评价正文。 */
    String content,
    /** 追加评价内容。 */
    String followUp,
    /** 该举报记录的举报原因。 */
    String reason,
    /** 记录创建时间。 */
    LocalDateTime createdAt
) {
}
