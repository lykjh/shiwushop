package com.shiwushop.marketing.vo;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.shiwushop.marketing.dto.*;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param id 营销活动 ID
 * @param activityCode 营销活动编号
 * @param versionNo 活动或审核资料的版本序号
 * @param status 营销活动当前的状态
 * @param name 营销活动的名称
 * @param type 营销活动的类型代码
 * @param startAt 活动或业务期间的开始时间
 * @param endAt 活动或业务期间的结束时间
 * @param eligibleLevelCodes 可参与活动或获得权益的会员等级代码列表
 * @param rulesText 活动规则的保存文本
 * @param scopes 活动规则适用的 SKU 范围
 * @param tiers 活动配置的各个优惠档位
 * @param couponRule 活动的优惠券发放、使用和有效期规则
 * @param budgetProposals 活动待确认的预算提案
 * @param createdAt 记录的创建时间
 * @param reviewedAt 审核决定的提交时间
 * @param reviewReason 审核意见或拒绝原因
 * @param agreementsComplete 活动所需的商家预算协议是否已全部确认
 */
public record ActivityAdminVO(
    /** 当前记录 ID。 */
    Long id,
    /** 同一活动跨修订版本的业务代码。 */
    String activityCode,
    /** 活动版本号。 */
    int versionNo,
    /** 活动状态：DRAFT、PENDING_REVIEW、APPROVED、RUNNING、ENDED、REJECTED、PAUSED、TERMINATED。 */
    String status,
    /** 名称。 */
    String name,
    /** 营销活动类型。 */
    String type,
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
    List<TierDraft> tiers,
    /** 发券模板规则。 */
    CouponRuleDraft couponRule,
    /** 平台及商家的预算承担方案。 */
    List<BudgetProposal> budgetProposals,
    /** 记录创建时间。 */
    OffsetDateTime createdAt,
    /** 审核完成时间。 */
    OffsetDateTime reviewedAt,
    /** 审核意见。 */
    String reviewReason,
    /** 活动所需承担协议是否均已确认。 */
    boolean agreementsComplete
) {
    /**
     * @param id 营销活动 ID
     * @param shopId 店铺 ID
     * @param draft 待保存或待提交审核的草稿
     */
    public record Scope(
        /** 当前记录 ID。 */
        Long id,
        /** 所属店铺 ID。 */
        Long shopId,
        /** 该记录对应的活动规则配置。 */
        @JsonUnwrapped ScopeDraft draft
    ) {
    }

    /**
     * @param activity 关联的营销活动
     * @param etag 文件内容的 HTTP 缓存标识
     */
    public record Version(
        /** 营销活动详情。 */
        ActivityAdminVO activity,
        /** 活动版本校验标识，用于并发编辑校验。 */
        String etag
    ) {
    }

    /**
     * @param items 当前返回的明细列表
     * @param hasMore 当前结果页之后是否还有记录
     * @param nextCursor 继续读取下一页时使用的游标
     */
    public record Page(
        /** 当前对象的明细列表。 */
        List<ActivityAdminVO> items,
        /** 是否还有下一页。 */
        boolean hasMore,
        /** 下一页查询游标。 */
        Long nextCursor
    ) {
    }
}
