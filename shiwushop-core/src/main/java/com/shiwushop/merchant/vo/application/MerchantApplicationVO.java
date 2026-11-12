package com.shiwushop.merchant.vo.application;

import java.time.LocalDate;
import java.util.List;

/** 只供申请人和有权管理员查看；公开店铺接口从不返回证照 ID。
 * @param id 商家入驻申请 ID
 * @param shopId 店铺 ID
 * @param shopName 店铺展示名称
 * @param businessType 普通、秒杀、拼团、砍价或积分兑换等交易类型
 * @param status 商家入驻申请当前的状态
 * @param version 记录当前的并发控制版本
 * @param rejectReason 审核驳回的原因
 * @param documents 申请或审核关联的证照列表
 */
public record MerchantApplicationVO(
    /** 入驻申请 ID。 */
    Long id,
    /** 所属店铺 ID。 */
    Long shopId,
    /** 店铺名称。 */
    String shopName,
    /** 入驻经营类型：PERSONAL 个人、REGISTERED 注册经营主体、FOOD_HANDLING 食品经营。 */
    String businessType,
    /** 入驻申请状态：DRAFT 草稿、SUBMITTED 已提交、APPROVED 通过、REJECTED 驳回、WITHDRAWN 撤回。 */
    String status,
    /** 并发更新版本号。 */
    Long version,
    /** 驳回原因。 */
    String rejectReason,
    /** 本次入驻申请的资质文件列表。 */
    List<Document> documents
) {
    /**
     * @param documentType 证照或附件的用途类型
     * @param mediaId 上传文件对应的媒体记录 ID
     * @param validUntil 资质、配置或业务资格的有效期截止时间
     */
    public record Document(
        /** 入驻资质文件类型。 */
        String documentType,
        /** 媒体资源 ID。 */
        Long mediaId,
        /** 资质文件有效截止日期。 */
        LocalDate validUntil
    ) {
    }
}
