package com.shiwushop.marketing.vo;

import com.shiwushop.marketing.model.CouponCode;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * @param id 兑换码 ID
 * @param activityId 营销活动 ID
 * @param codeKind 兑换码的使用类型
 * @param maxRedemptions 兑换码可成功兑换的次数上限
 * @param redeemedCount 兑换码累计成功兑换的次数
 * @param expiresAt 凭证、活动资格或记录的失效时间
 * @param status 兑换码当前的状态
 */
public record CouponCodeVO(
    /** 兑换码记录 ID。 */
    Long id,
    /** 关联营销活动 ID。 */
    Long activityId,
    /** 兑换码类型：PUBLIC 公共码、SINGLE 单次码。 */
    String codeKind,
    /** 兑换码允许的最大兑换次数。 */
    int maxRedemptions,
    /** 兑换码已成功兑换次数。 */
    int redeemedCount,
    /** 有效截止时间。 */
    OffsetDateTime expiresAt,
    /** 兑换码状态：ACTIVE 启用、DISABLED 停用。 */
    String status
) {
    public static CouponCodeVO from(CouponCode code) {
        return new CouponCodeVO(code.getId(), code.getActivityId(), code.getCodeKind(), code.getMaxRedemptions(),
                code.getRedeemedCount(),
                code.getExpiresAt().atOffset(ZoneOffset.ofHours(8)), code.getStatus());
    }

    /**
     * @param items 当前返回的明细列表
     * @param hasMore 当前结果页之后是否还有记录
     * @param nextCursor 继续读取下一页时使用的游标
     */
    public record Page(
        /** 当前对象的明细列表。 */
        List<CouponCodeVO> items,
        /** 是否还有下一页。 */
        boolean hasMore,
        /** 下一页查询游标。 */
        Long nextCursor
    ) {
    }
}
