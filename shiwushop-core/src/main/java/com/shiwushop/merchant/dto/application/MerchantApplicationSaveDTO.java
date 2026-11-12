package com.shiwushop.merchant.dto.application;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * @param shopName 店铺展示名称
 * @param businessType 普通、秒杀、拼团、砍价或积分兑换等交易类型
 * @param documents 申请或审核关联的证照列表
 */
public record MerchantApplicationSaveDTO(
    /** 店铺名称。 */
    @NotBlank @Size(max = 100) String shopName,
    /** 入驻经营类型：PERSONAL 个人、REGISTERED 注册经营主体、FOOD_HANDLING 食品经营。 */
    @NotBlank String businessType,
    /** 本次入驻申请的资质文件列表。 */
    @NotEmpty List<@Valid Document> documents
) {
    /**
     * @param documentType 证照或附件的用途类型
     * @param mediaId 上传文件对应的媒体记录 ID
     * @param validUntil 资质、配置或业务资格的有效期截止时间
     */
    public record Document(
        /** 入驻资质文件类型。 */
        @NotBlank String documentType,
        /** 媒体资源 ID。 */
        @NotNull @Positive Long mediaId,
        /** 资质文件有效截止日期。 */
        LocalDate validUntil
    ) {
    }
}
