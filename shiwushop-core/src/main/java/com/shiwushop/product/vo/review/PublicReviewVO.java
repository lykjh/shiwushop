package com.shiwushop.product.vo.review;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @param id 商品评价 ID
 * @param rating 用户对商品给出的评分
 * @param content 用户提交或系统展示的正文内容
 * @param followUp 买家的追评内容
 * @param createdAt 记录的创建时间
 * @param followUpAt 买家发表追评的时间
 * @param imageMediaIds 关联图片的媒体 ID 列表
 * @param followUpImageMediaIds 追评关联的图片媒体 ID 列表
 */
public record PublicReviewVO(
    /** 当前记录 ID。 */
    Long id,
    /** 商品评价星级。 */
    Integer rating,
    /** 评价正文。 */
    String content,
    /** 追加评价内容。 */
    String followUp,
    /** 记录创建时间。 */
    LocalDateTime createdAt,
    /** 追加评价时间。 */
    LocalDateTime followUpAt,
    /** 图片媒体 ID 列表。 */
    List<Long> imageMediaIds,
    /** 追评图片媒体 ID 列表。 */
    List<Long> followUpImageMediaIds
) {
}
