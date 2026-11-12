package com.shiwushop.product.mapper.review;

import com.shiwushop.product.entity.review.ProductReview;
import com.shiwushop.product.vo.review.PendingReviewReportVO;
import com.shiwushop.product.vo.review.ReviewSummaryVO;
import com.shiwushop.product.vo.query.review.ReviewEligibility;
import com.shiwushop.product.vo.query.review.ReviewImageRow;
import com.shiwushop.product.vo.query.review.ReviewReportRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 保存订单评价、公开评分汇总以及举报和审核记录。 */
public interface ProductReviewMapper {
    /** 加锁读取订单，串行化评价与退款等订单操作。 */
    Long lockOrder(@Param("orderId") Long orderId);

    /** 在指定买家范围内查询评价所属订单 ID。 */
    Long selectOrderIdByReviewId(@Param("reviewId") Long reviewId, @Param("buyerId") Long buyerId);

    /** 加锁读取订单项的评价资格所需状态。 */
    ReviewEligibility selectEligibilityForUpdate(@Param("orderItemId") Long orderItemId);

    /** 按订单项查询已存在的评价 ID。 */
    Long selectIdByOrderItemId(@Param("orderItemId") Long orderItemId);

    /** 写入订单项对应的首评。 */
    int insertReview(ProductReview review);

    /** 保存首评或追评关联的媒体及排列顺序。 */
    int insertImage(@Param("reviewId") Long reviewId, @Param("mediaId") Long mediaId,
                    @Param("phase") String phase, @Param("position") int position);

    /** 按评价 ID 加锁读取评价。 */
    ProductReview selectForUpdate(@Param("reviewId") Long reviewId);

    /** 按订单项加锁读取评价。 */
    ProductReview selectForUpdateByOrderItemId(@Param("orderItemId") Long orderItemId);

    /** 将指定评价标记为不再参与公开评分汇总。 */
    int excludeFromSummary(@Param("reviewId") Long reviewId);

    /** 把一条评分计入商品评分汇总。 */
    int addToSummary(@Param("productId") Long productId, @Param("rating") int rating);

    /** 从商品评分汇总中扣除一条评分。 */
    int removeFromSummary(@Param("productId") Long productId, @Param("rating") int rating);

    /** 保存评价追评内容。 */
    int addFollowUp(@Param("reviewId") Long reviewId, @Param("content") String content);

    /** 将评价标记为已删除。 */
    int softDelete(@Param("reviewId") Long reviewId);

    /** 判断指定评价是否处于公开可见状态。 */
    boolean isPublicReview(@Param("reviewId") Long reviewId);

    /** 保存指定用户提交的评价举报。 */
    int insertReport(@Param("reviewId") Long reviewId, @Param("reporterId") Long reporterId,
                     @Param("reason") String reason);

    /** 按 ID 游标列出待处理的评价举报。 */
    List<PendingReviewReportVO> selectPendingReports(@Param("afterId") Long afterId, @Param("limit") int limit);

    /** 按 ID 读取评价举报。 */
    ReviewReportRow selectReport(@Param("reportId") Long reportId);

    /** 按 ID 加锁读取评价举报。 */
    ReviewReportRow selectReportForUpdate(@Param("reportId") Long reportId);

    /** 登记举报处理人、结论及相关审核信息。 */
    int resolveReport(@Param("reportId") Long reportId, @Param("adminId") Long adminId,
                      @Param("decision") String decision);

    /** 将指定评价标记为已隐藏。 */
    int hideReview(@Param("reviewId") Long reviewId);

    /** 保存评价和举报关联的审核操作审计。 */
    int insertModerationAudit(@Param("reviewId") Long reviewId, @Param("reportId") Long reportId,
                              @Param("adminId") Long adminId, @Param("decision") String decision,
                              @Param("reason") String reason);

    /** 判断商品是否符合公开展示条件。 */
    boolean isPublicProduct(@Param("productId") Long productId);

    /** 按商品及游标查询公开评价。 */
    List<ProductReview> selectPublicPage(@Param("productId") Long productId,
                                         @Param("afterId") Long afterId, @Param("limit") int limit);

    /** 批量读取传入评价的图片，按首评或追评阶段和位置排序。 */
    List<ReviewImageRow> selectPublicImages(@Param("reviewIds") List<Long> reviewIds);

    /** 读取商品的公开评分汇总。 */
    ReviewSummaryVO selectSummary(@Param("productId") Long productId);
}
