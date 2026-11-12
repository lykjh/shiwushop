package com.shiwushop.marketing.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param items 当前返回的明细列表
 * @param hasMore 当前结果页之后是否还有记录
 * @param nextAfterId 请求下一页时携带的 ID 游标
 */
public record ParticipationPage(
    /** 当前对象的明细列表。 */
    List<Participation> items,
    /** 是否还有下一页。 */
    boolean hasMore,
    /** 下一页的起始 ID 游标。 */
    Long nextAfterId
) {
    /**
     * @param id 活动参与记录 ID
     * @param type 活动参与记录的类型代码
     * @param activityId 营销活动 ID
     * @param activitySkuId 活动 SKU ID
     * @param orderId 订单 ID
     * @param groupId 拼团单 ID
     * @param bargainId 砍价单 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param status 活动参与记录当前的状态
     * @param expiresAt 凭证、活动资格或记录的失效时间
     * @param paidAt 实际支付发生的时间
     */
    public record Participation(
        /** 当前记录 ID。 */
        long id,
        /** 营销活动类型。 */
        String type,
        /** 关联营销活动 ID。 */
        long activityId,
        /** 活动商品范围记录 ID，不是 SKU ID。 */
        long activitySkuId,
        /** 关联订单 ID。 */
        Long orderId,
        /** 拼团团实例 ID。 */
        Long groupId,
        /** 砍价实例 ID。 */
        Long bargainId,
        /** 商品件数。 */
        int quantity,
        /** 活动参与资格状态。 */
        String status,
        /** 有效截止时间。 */
        OffsetDateTime expiresAt,
        /** 支付或结算完成时间。 */
        OffsetDateTime paidAt
    ) {
    }
}
