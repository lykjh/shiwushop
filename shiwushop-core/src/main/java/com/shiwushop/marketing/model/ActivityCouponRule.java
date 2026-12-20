package com.shiwushop.marketing.model;

import com.shiwushop.marketing.dto.CouponRuleDraft;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * @param faceAmount 优惠券的面额，单位为元
 * @param thresholdAmount 可使用本项权益所需达到的金额门槛，单位为元
 * @param issueLimit 券活动允许发放的总张数上限
 * @param perUserLimit 每个用户允许使用或购买的次数、数量上限
 * @param claimEndAt 活动停止领券的时间
 * @param validityDays 权益生效后可使用的天数
 * @param fixedExpireAt 领券后统一使用的固定到期时间
 * @param grantMode 优惠券发放方式
 * @param memberLevelCode 当前或成交时对应的会员等级代码
 */
public record ActivityCouponRule(
    Long activityId,
    /** 单张优惠券面额，单位元。 */
    BigDecimal faceAmount,
    /** 享受该优惠所需的门槛金额，单位元。 */
    BigDecimal thresholdAmount,
    /** 优惠券模板总发行张数上限。 */
    Integer issueLimit,
    /** 每个账号累计可获得的券张数上限。 */
    Integer perUserLimit,
    /** 优惠券领取截止时间。 */
    LocalDateTime claimEndAt,
    /** 优惠券有效期天数。 */
    Integer validityDays,
    /** 优惠券模板指定的统一到期时间。 */
    LocalDateTime fixedExpireAt,
    /** 发券方式：MEMBERSHIP 月券、CLAIM 领取、CODE 兑换、COMPENSATION 补偿。 */
    String grantMode,
    /** MEMBERSHIP 月券模板面向的会员等级；其他发券方式为空。 */
    String memberLevelCode
) {
    public CouponRuleDraft draft() {
        return new CouponRuleDraft(faceAmount, thresholdAmount, issueLimit, perUserLimit,
                claimEndAt.atOffset(ZoneOffset.ofHours(8)), validityDays,
                fixedExpireAt == null ? null : fixedExpireAt.atOffset(ZoneOffset.ofHours(8)), grantMode,
                memberLevelCode);
    }
}
