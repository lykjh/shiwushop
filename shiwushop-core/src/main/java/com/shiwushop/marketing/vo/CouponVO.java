package com.shiwushop.marketing.vo;

import com.shiwushop.marketing.model.UserCoupon;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * @param id 优惠券 ID
 * @param activityId 营销活动 ID
 * @param grantId 优惠券发放记录 ID
 * @param name 优惠券的名称
 * @param faceAmount 优惠券的面额，单位为元
 * @param thresholdAmount 可使用本项权益所需达到的金额门槛，单位为元
 * @param validFrom 凭证或权益开始生效的时间
 * @param expiresAt 凭证、活动资格或记录的失效时间
 * @param status 优惠券当前的状态
 * @param shopIds 店铺 ID 集合
 * @param skuIds 商品 SKU ID 集合
 * @param reservedOrderId 当前占用这张优惠券的订单 ID
 * @param usedOrderId 已使用该张券的订单 ID
 */
public record CouponVO(
    /** 当前记录 ID。 */
    Long id,
    /** 关联营销活动 ID。 */
    Long activityId,
    /** 发券义务 ID；同一义务可产生多张券。 */
    Long grantId,
    /** 名称。 */
    String name,
    /** 单张优惠券面额，单位元。 */
    BigDecimal faceAmount,
    /** 享受该优惠所需的门槛金额，单位元。 */
    BigDecimal thresholdAmount,
    /** 优惠券生效时间。 */
    OffsetDateTime validFrom,
    /** 有效截止时间。 */
    OffsetDateTime expiresAt,
    /** 券状态：AVAILABLE 可用、RESERVED 占用、USED 核销、EXPIRED 过期。 */
    String status,
    /** 优惠券适用的店铺 ID 列表。 */
    List<Long> shopIds,
    /** 优惠券适用的 SKU ID 列表。 */
    List<Long> skuIds,
    /** 当前占用该券的订单 ID。 */
    Long reservedOrderId,
    /** 已核销该券的订单 ID。 */
    Long usedOrderId
) {
    public static CouponVO from(UserCoupon coupon, List<Long> shops, List<Long> skus, LocalDateTime now) {
        String status = coupon.getStatus().equals("AVAILABLE") &&
                !coupon.getExpiresAt().isAfter(now) ? "EXPIRED" : coupon.getStatus();
        return new CouponVO(coupon.getId(), coupon.getActivityId(), coupon.getGrantId(), coupon.getName(),
                coupon.getFaceAmount(),
                coupon.getThresholdAmount(), coupon.getValidFrom().atOffset(ZoneOffset.ofHours(8)),
                coupon.getExpiresAt().atOffset(ZoneOffset.ofHours(8)), status, shops, skus, coupon.getReservedOrderId(),
                coupon.getUsedOrderId());
    }

    /**
     * @param items 当前返回的明细列表
     * @param hasMore 当前结果页之后是否还有记录
     * @param nextCursor 继续读取下一页时使用的游标
     */
    public record Page(
        /** 当前对象的明细列表。 */
        List<CouponVO> items,
        /** 是否还有下一页。 */
        boolean hasMore,
        /** 下一页查询游标。 */
        Long nextCursor
    ) {
    }
}
