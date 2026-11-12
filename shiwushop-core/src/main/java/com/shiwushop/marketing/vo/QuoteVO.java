package com.shiwushop.marketing.vo;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param quoteHash 用于校验下单报价是否仍一致的摘要
 * @param calculatedAt 本次报价或结算结果的计算时间
 * @param businessType 普通、秒杀、拼团、砍价或积分兑换等交易类型
 * @param memberLevelCode 当前或成交时对应的会员等级代码
 * @param originalAmount 应用优惠前的原始金额，单位为元
 * @param discountAmount 从原价中扣减的优惠金额，单位为元
 * @param totalAmount 当前订单或账单的金额合计，单位为元
 * @param totalPointUnits 当前业务涉及的积分最小单位总数
 * @param shops 当前查询涉及的店铺列表
 * @param couponCandidates 报价时可参与计算的优惠券
 * @param rewardPreview 订单成交后预计获得的会员权益
 */
public record QuoteVO(
    /** 服务端报价指纹，下单时复核报价是否变化。 */
    String quoteHash,
    /** 本次服务端报价计算时间。 */
    OffsetDateTime calculatedAt,
    /** 交易类型：NORMAL 普通、FLASH 秒杀、GROUP 拼团、BARGAIN 砍价、POINTS 积分兑换。 */
    String businessType,
    /** 本次报价采用的会员等级代码。 */
    String memberLevelCode,
    /** 按普通原价计算的商品总额，单位元。 */
    BigDecimal originalAmount,
    /** 分配给当前对象的优惠金额，单位元。 */
    BigDecimal discountAmount,
    /** 现金应付总额，单位元。 */
    BigDecimal totalAmount,
    /** 本次结算应付的积分最小单位总数；100 单位为 1 积分。 */
    long totalPointUnits,
    /** 按店铺分组的报价结果。 */
    List<Shop> shops,
    /** 本次报价的候选券及可用性。 */
    List<CouponCandidate> couponCandidates,
    /** 本次报价的预计成长与积分。 */
    RewardPreview rewardPreview
) {
    /**
     * @param shopId 店铺 ID
     * @param originalAmount 应用优惠前的原始金额，单位为元
     * @param discountAmount 从原价中扣减的优惠金额，单位为元
     * @param totalAmount 当前订单或账单的金额合计，单位为元
     * @param pointUnits 积分最小单位数，100 单位为 1 积分
     * @param selectedUserCouponId 本次结算明确选择的用户券 ID
     * @param reductionActivityId 适用的满减活动 ID
     * @param giftActivityId 提供赠品权益的活动 ID
     * @param items 当前返回的明细列表
     */
    public record Shop(
        /** 所属店铺 ID。 */
        Long shopId,
        /** 按普通原价计算的商品总额，单位元。 */
        BigDecimal originalAmount,
        /** 分配给当前对象的优惠金额，单位元。 */
        BigDecimal discountAmount,
        /** 现金应付总额，单位元。 */
        BigDecimal totalAmount,
        /** 本单或本店应付的积分最小单位数；100 单位为 1 积分。 */
        long pointUnits,
        /** 本店本次选中的用户券 ID；未用券时为空。 */
        Long selectedUserCouponId,
        /** 选用的满减活动 ID。 */
        Long reductionActivityId,
        /** 选用的满赠活动 ID。 */
        Long giftActivityId,
        /** 当前对象的明细列表。 */
        List<Item> items
    ) {
    }

    /**
     * @param skuId 商品 SKU ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param itemKind 明细类型，例如普通销售项或赠品
     * @param originalUnitPrice 应用活动或会员优惠前的商品单价
     * @param unitPrice 单件商品的销售金额，单位为元
     * @param lineAmount 当前商品明细按单价和件数计算的金额
     * @param discountAmount 从原价中扣减的优惠金额，单位为元
     * @param payableAmount 扣除适用优惠后应付的金额，单位为元
     * @param activitySkuId 活动 SKU ID
     * @param benefits 适用于该订单或商品的权益明细
     */
    public record Item(
        /** 商品规格（SKU）ID。 */
        Long skuId,
        /** 商品件数。 */
        int quantity,
        /** 订单明细类型：SALE 销售、GIFT 赠品、REDEEM 积分兑换。 */
        String itemKind,
        /** 优惠前的普通单价快照，单位元。 */
        BigDecimal originalUnitPrice,
        /** 普通价、会员价及活动价择优后的单价，单位元。 */
        BigDecimal unitPrice,
        /** 单价优惠后、满减及用券前的明细小计，单位元。 */
        BigDecimal lineAmount,
        /** 分配给当前对象的优惠金额，单位元。 */
        BigDecimal discountAmount,
        /** 扣除优惠后的应付金额，单位元。 */
        BigDecimal payableAmount,
        /** 活动商品范围记录 ID，不是 SKU ID。 */
        Long activitySkuId,
        /** 该明细参与的优惠及金额。 */
        List<Benefit> benefits
    ) {
    }

    /**
     * @param activityId 营销活动 ID
     * @param kind 当前动作、记录或来源的类型
     * @param discountAmount 从原价中扣减的优惠金额，单位为元
     */
    public record Benefit(
        /** 关联营销活动 ID。 */
        Long activityId,
        /** 该项优惠类型，如 MEMBER、LIMITED、COUPON 或 FULL_REDUCTION。 */
        String kind,
        /** 分配给当前对象的优惠金额，单位元。 */
        BigDecimal discountAmount
    ) {
    }

    /**
     * @param userCouponId 发到用户账户中的优惠券 ID
     * @param shopId 店铺 ID
     * @param usable 当前用户是否可以使用该项权益
     * @param reason 优惠券此次处理或状态变化的原因
     * @param savingAmount 使用本项优惠可节省的金额，单位为元
     */
    public record CouponCandidate(
        /** 用户持有的优惠券实例 ID。 */
        Long userCouponId,
        /** 所属店铺 ID。 */
        Long shopId,
        /** 该优惠券是否可用于本次报价。 */
        boolean usable,
        /** 该券不可用于当前报价的原因代码；可用时为空。 */
        String reason,
        /** 本次报价实际可抵扣的金额，不直接以券面额作为推荐依据，单位元。 */
        BigDecimal savingAmount
    ) {
    }

    /**
     * @param pointUnits 积分最小单位数，100 单位为 1 积分
     * @param growthAmount 当前已累计的成长值
     * @param exclusionReason 该条记录被排除出处理范围的原因
     */
    public record RewardPreview(
        /** 本次报价预计可获得的积分最小单位数；100 单位为 1 积分。 */
        long pointUnits,
        /** 本次报价预计可获得的成长金额，单位元。 */
        BigDecimal growthAmount,
        /** 权益不入账的原因代码。 */
        String exclusionReason
    ) {
    }
}
