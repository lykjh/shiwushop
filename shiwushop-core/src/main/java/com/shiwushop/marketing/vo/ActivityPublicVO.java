package com.shiwushop.marketing.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shiwushop.marketing.dto.MemberPrices;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param id 营销活动 ID
 * @param activityCode 营销活动编号
 * @param versionNo 活动或审核资料的版本序号
 * @param name 营销活动的名称
 * @param type 营销活动的类型代码
 * @param status 当前营销活动的公开状态
 * @param startAt 活动或业务期间的开始时间
 * @param endAt 活动或业务期间的结束时间
 * @param eligibleLevelCodes 可参与活动或获得权益的会员等级代码列表
 * @param rulesText 活动规则的保存文本
 * @param scopes 活动规则适用的 SKU 范围
 * @param tiers 活动配置的各个优惠档位
 * @param couponRule 活动的优惠券发放、使用和有效期规则
 */
public record ActivityPublicVO(
    /** 当前记录 ID。 */
    Long id,
    /** 同一活动跨修订版本的业务代码。 */
    String activityCode,
    /** 活动版本号。 */
    int versionNo,
    /** 名称。 */
    String name,
    /** 营销活动类型。 */
    String type,
    /** 活动状态：DRAFT、PENDING_REVIEW、APPROVED、RUNNING、ENDED、REJECTED、PAUSED、TERMINATED。 */
    String status,
    /** 活动开始时间。 */
    OffsetDateTime startAt,
    /** 活动结束时间。 */
    OffsetDateTime endAt,
    /** 允许参与活动的会员等级代码列表。 */
    List<String> eligibleLevelCodes,
    /** 面向用户展示的活动规则说明。 */
    String rulesText,
    /** 活动适用的商品范围。 */
    List<Scope> scopes,
    /** 满减或满赠门槛阶梯。 */
    List<Tier> tiers,
    /** 发券模板规则。 */
    CouponRule couponRule
) {
    /**
     * @param id 营销活动 ID
     * @param activityCode 营销活动编号
     * @param versionNo 活动或审核资料的版本序号
     * @param name 营销活动的名称
     * @param type 营销活动的类型代码
     * @param status 营销活动当前的状态
     * @param startAt 活动或业务期间的开始时间
     * @param endAt 活动或业务期间的结束时间
     * @param eligibleLevelCodes 可参与活动或获得权益的会员等级代码列表
     * @param rulesText 活动规则的保存文本
     */
    public record Card(
        /** 当前记录 ID。 */
        Long id,
        /** 同一活动跨修订版本的业务代码。 */
        String activityCode,
        /** 活动版本号。 */
        int versionNo,
        /** 名称。 */
        String name,
        /** 营销活动类型。 */
        String type,
        /** 活动状态：DRAFT、PENDING_REVIEW、APPROVED、RUNNING、ENDED、REJECTED、PAUSED、TERMINATED。 */
        String status,
        /** 活动开始时间。 */
        OffsetDateTime startAt,
        /** 活动结束时间。 */
        OffsetDateTime endAt,
        /** 允许参与活动的会员等级代码列表。 */
        List<String> eligibleLevelCodes,
        /** 面向用户展示的活动规则说明。 */
        String rulesText
    ) {
    }

    /**
     * @param items 当前返回的明细列表
     * @param hasMore 当前结果页之后是否还有记录
     * @param nextCursor 继续读取下一页时使用的游标
     */
    public record Page(
        /** 当前对象的明细列表。 */
        List<Card> items,
        /** 是否还有下一页。 */
        boolean hasMore,
        /** 下一页查询游标。 */
        Long nextCursor
    ) {
    }

    /**
     * @param id 营销活动 ID
     * @param skuId 商品 SKU ID
     * @param shopId 店铺 ID
     * @param scopeRole 活动 SKU 在活动范围内的用途
     * @param memberPrices 按会员等级配置的商品价格
     * @param activityPrice 活动适用的销售单价
     * @param perUserLimit 每个用户允许使用或购买的次数、数量上限
     * @param salesLimit 活动 SKU 可销售的总件数上限
     * @param teamSize 一个团成功所需的成员人数
     * @param participationSeconds 活动参与资格的持续时间，单位为秒
     * @param bargainStartPrice 砍价开始时的商品金额
     * @param bargainTargetPrice 砍价达标所需的目标金额
     * @param requiredHelpers 砍价达标所需的有效助力人数
     * @param dailyHelpLimit 同一用户每天可用的助力次数上限
     * @param maxOpenSessions 可同时保留的登录会话数上限
     * @param pointCostUnits 兑换所需的积分最小单位数
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Scope(
        /** 当前记录 ID。 */
        Long id,
        /** 商品规格（SKU）ID。 */
        Long skuId,
        /** 所属店铺 ID。 */
        Long shopId,
        /** 商品在活动中的角色：SALE 销售、GIFT 赠品、REDEEM 积分兑换。 */
        String scopeRole,
        /** 白银、黄金及铂金三个等级的会员单价。 */
        MemberPrices memberPrices,
        /** 活动单价，单位元。 */
        BigDecimal activityPrice,
        /** 每个账号的累计参与上限。 */
        Integer perUserLimit,
        /** 活动商品总销售上限。 */
        Integer salesLimit,
        /** 拼团成团人数。 */
        Integer teamSize,
        /** 活动参与资格有效时长，单位秒。 */
        Integer participationSeconds,
        /** 砍价起始单价，单位元。 */
        BigDecimal bargainStartPrice,
        /** 砍价目标单价，单位元。 */
        BigDecimal bargainTargetPrice,
        /** 完成砍价所需的助力人数。 */
        Integer requiredHelpers,
        /** 每个账号在该活动每日助力次数上限。 */
        Integer dailyHelpLimit,
        /** 该活动商品允许同时进行的砍价场次总上限。 */
        Integer maxOpenSessions,
        /** 单件兑换所需的积分最小单位数；100 单位为 1 积分。 */
        Long pointCostUnits
    ) {
    }

    /**
     * @param id 营销活动 ID
     * @param thresholdAmount 可使用本项权益所需达到的金额门槛，单位为元
     * @param reductionAmount 满足门槛后扣减的金额
     * @param giftSkuId 赠品 SKU ID
     * @param giftQuantity 活动赠品的件数
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Tier(
        /** 当前记录 ID。 */
        Long id,
        /** 享受该优惠所需的门槛金额，单位元。 */
        BigDecimal thresholdAmount,
        /** 达到阶梯门槛时减免的金额，单位元。 */
        BigDecimal reductionAmount,
        /** 赠品 SKU ID。 */
        Long giftSkuId,
        /** 满足阶梯条件时赠送的商品件数。 */
        Integer giftQuantity
    ) {
    }

    /**
     * @param faceAmount 优惠券的面额，单位为元
     * @param thresholdAmount 可使用本项权益所需达到的金额门槛，单位为元
     * @param perUserLimit 每个用户允许使用或购买的次数、数量上限
     * @param claimEndAt 活动停止领券的时间
     * @param validityDays 权益生效后可使用的天数
     * @param fixedExpireAt 领券后统一使用的固定到期时间
     * @param grantMode 优惠券发放方式
     * @param memberLevelCode 当前或成交时对应的会员等级代码
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CouponRule(
        /** 单张优惠券面额，单位元。 */
        BigDecimal faceAmount,
        /** 享受该优惠所需的门槛金额，单位元。 */
        BigDecimal thresholdAmount,
        /** 每个账号累计可获得的券张数上限。 */
        Integer perUserLimit,
        /** 优惠券领取截止时间。 */
        OffsetDateTime claimEndAt,
        /** 优惠券有效期天数。 */
        Integer validityDays,
        /** 优惠券模板指定的统一到期时间。 */
        OffsetDateTime fixedExpireAt,
        /** 发券方式：MEMBERSHIP 月券、CLAIM 领取、CODE 兑换、COMPENSATION 补偿。 */
        String grantMode,
        /** MEMBERSHIP 月券模板面向的会员等级。 */
        String memberLevelCode
    ) {
    }
}
