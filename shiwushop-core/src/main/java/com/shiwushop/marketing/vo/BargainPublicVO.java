package com.shiwushop.marketing.vo;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param id 砍价单 ID
 * @param activityId 营销活动 ID
 * @param activitySkuId 活动 SKU ID
 * @param skuId 商品 SKU ID
 * @param status 砍价单当前的状态
 * @param startAmount 活动开始时的金额
 * @param targetAmount 活动或调整希望达到的金额
 * @param currentAmount 砍价单当前价格，单位为元
 * @param requiredHelpers 砍价达标所需的有效助力人数
 * @param helpCount 砍价单已接受的有效助力次数
 * @param helpExpiresAt 砍价单停止接受助力的时间
 * @param purchaseExpiresAt 活动参与者允许完成下单的截止时间
 */
public record BargainPublicVO(
    /** 当前记录 ID。 */
    long id,
    /** 关联营销活动 ID。 */
    long activityId,
    /** 活动商品范围记录 ID，不是 SKU ID。 */
    long activitySkuId,
    /** 商品规格（SKU）ID。 */
    long skuId,
    /** 砍价状态：ACTIVE 助力中、QUALIFIED 可购买、ORDERED 已下单、EXPIRED 过期、CLOSED 关闭。 */
    String status,
    /** 本场砍价的起始金额，单位元。 */
    BigDecimal startAmount,
    /** 本场砍价的目标金额，单位元。 */
    BigDecimal targetAmount,
    /** 砍价当前金额，单位元。 */
    BigDecimal currentAmount,
    /** 完成砍价所需的助力人数。 */
    int requiredHelpers,
    /** 当前已成功助力次数。 */
    int helpCount,
    /** 本场砍价助力截止时间。 */
    OffsetDateTime helpExpiresAt,
    /** 砍价成功后的购买截止时间。 */
    OffsetDateTime purchaseExpiresAt
) {
    /**
     * @param id 砍价单 ID
     * @param activityId 营销活动 ID
     * @param activitySkuId 活动 SKU ID
     * @param skuId 商品 SKU ID
     * @param status 砍价单当前的状态
     * @param startAmount 活动开始时的金额
     * @param targetAmount 活动或调整希望达到的金额
     * @param currentAmount 砍价单当前价格，单位为元
     * @param requiredHelpers 砍价达标所需的有效助力人数
     * @param helpCount 砍价单已接受的有效助力次数
     * @param helpExpiresAt 砍价单停止接受助力的时间
     * @param purchaseExpiresAt 活动参与者允许完成下单的截止时间
     * @param participationId 营销活动参与记录 ID
     * @param orderId 订单 ID
     * @param canPurchase 商品或 SKU 当前是否允许购买
     */
    public record Mine(
        /** 当前记录 ID。 */
        long id,
        /** 关联营销活动 ID。 */
        long activityId,
        /** 活动商品范围记录 ID，不是 SKU ID。 */
        long activitySkuId,
        /** 商品规格（SKU）ID。 */
        long skuId,
        /** 砍价状态：ACTIVE 助力中、QUALIFIED 可购买、ORDERED 已下单、EXPIRED 过期、CLOSED 关闭。 */
        String status,
        /** 本场砍价的起始金额，单位元。 */
        BigDecimal startAmount,
        /** 本场砍价的目标金额，单位元。 */
        BigDecimal targetAmount,
        /** 砍价当前金额，单位元。 */
        BigDecimal currentAmount,
        /** 完成砍价所需的助力人数。 */
        int requiredHelpers,
        /** 当前已成功助力次数。 */
        int helpCount,
        /** 本场砍价助力截止时间。 */
        OffsetDateTime helpExpiresAt,
        /** 砍价成功后的购买截止时间。 */
        OffsetDateTime purchaseExpiresAt,
        /** 活动参与资格记录 ID。 */
        long participationId,
        /** 关联订单 ID。 */
        Long orderId,
        /** 当前砍价资格是否允许下单。 */
        boolean canPurchase
    ) {
    }

    /**
     * @param items 当前返回的明细列表
     * @param hasMore 当前结果页之后是否还有记录
     * @param nextAfterId 请求下一页时携带的 ID 游标
     */
    public record Page(
        /** 当前对象的明细列表。 */
        List<Mine> items,
        /** 是否还有下一页。 */
        boolean hasMore,
        /** 下一页的起始 ID 游标。 */
        Long nextAfterId
    ) {
    }
}
