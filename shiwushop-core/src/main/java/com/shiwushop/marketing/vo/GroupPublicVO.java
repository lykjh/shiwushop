package com.shiwushop.marketing.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param id 拼团单 ID
 * @param activityId 营销活动 ID
 * @param activitySkuId 活动 SKU ID
 * @param skuId 商品 SKU ID
 * @param status 拼团单当前的状态
 * @param requiredMembers 拼团成功所需的已付款人数
 * @param paidMembers 当前团单已付款的人数
 * @param remainingSeats 当前拼团尚可预占的人数
 * @param openedAt 业务记录从待处理进入开放状态的时间
 * @param expiresAt 凭证、活动资格或记录的失效时间
 * @param succeededAt 业务进入成功状态的时间
 */
public record GroupPublicVO(
    /** 当前记录 ID。 */
    long id,
    /** 关联营销活动 ID。 */
    long activityId,
    /** 活动商品范围记录 ID，不是 SKU ID。 */
    long activitySkuId,
    /** 商品规格（SKU）ID。 */
    long skuId,
    /** 拼团状态：FORMING 组团中、SUCCEEDED 成团、FAILED 失败、CLOSED 关闭。 */
    String status,
    /** 该团要求的成团人数。 */
    int requiredMembers,
    /** 该团已付款人数。 */
    int paidMembers,
    /** 该团剩余可参与名额。 */
    int remainingSeats,
    /** 业务开启时间。 */
    OffsetDateTime openedAt,
    /** 有效截止时间。 */
    OffsetDateTime expiresAt,
    /** 拼团成功时间。 */
    OffsetDateTime succeededAt
) {
    /**
     * @param items 当前返回的明细列表
     * @param hasMore 当前结果页之后是否还有记录
     * @param nextAfterId 请求下一页时携带的 ID 游标
     */
    public record Page(
        /** 当前对象的明细列表。 */
        List<GroupPublicVO> items,
        /** 是否还有下一页。 */
        boolean hasMore,
        /** 下一页的起始 ID 游标。 */
        Long nextAfterId
    ) {
    }
}
