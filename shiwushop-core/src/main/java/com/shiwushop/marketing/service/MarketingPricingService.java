package com.shiwushop.marketing.service;

import com.shiwushop.marketing.dto.ShopChoice;
import com.shiwushop.marketing.vo.QuoteVO;

import java.math.BigDecimal;
import java.util.List;

/** 计算会员价、活动优惠、优惠券及各方承担金额。 */
public interface MarketingPricingService {
    /**
     * @param skuId 商品 SKU ID
     * @param shopId 店铺 ID
     * @param ownerUserId 当前店铺店主的用户 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param ordinaryPrice 未应用会员价和活动价的普通销售单价，单位为元
     */
    record Line(Long skuId, Long shopId, Long ownerUserId, int quantity, BigDecimal ordinaryPrice) {
    }

    /**
     * @param skuId 商品 SKU ID
     * @param shopId 店铺 ID
     * @param activityId 营销活动 ID
     * @param kind 当前动作、记录或来源的类型
     * @param userCouponId 发到用户账户中的优惠券 ID
     * @param tierId 优惠门槛档位 ID
     * @param amount 本次操作涉及的金额，单位为元
     * @param platformAmount 由平台承担的金额，单位为元
     * @param platformShareBp 平台承担比例，单位为基点，10000 基点为 100%
     * @param ruleSnapshot 业务发生时冻结的规则快照
     */
    record Allocation(Long skuId, Long shopId, Long activityId, String kind, Long userCouponId, Long tierId,
                      BigDecimal amount, BigDecimal platformAmount, int platformShareBp, String ruleSnapshot) {
    }

    /**
     * @param quote 本次结算的报价结果
     * @param allocations 当前业务关联的分摊明细
     */
    record Price(QuoteVO quote, List<Allocation> allocations) {
    }

    /** 预览与下单复用同一算法；lock=true 在调用方结算事务内锁定活动、限额及预算。 */
    Price price(Long user, String level, List<Line> lines, List<ShopChoice> choices, String addressHash, boolean lock);
}
