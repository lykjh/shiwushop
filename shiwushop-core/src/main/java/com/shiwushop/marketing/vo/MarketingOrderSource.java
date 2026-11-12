package com.shiwushop.marketing.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 交易在同一事务内使用的服务端活动来源，不接受客户端报价代替。
 * @param participationId 营销活动参与记录 ID
 * @param activityId 营销活动 ID
 * @param activitySkuId 活动 SKU ID
 * @param shopId 店铺 ID
 * @param productId 商品 ID
 * @param skuId 商品 SKU ID
 * @param quantity 当前订单项、发货项或商品操作的件数
 * @param cashTotal 本次业务的现金金额合计，单位为元
 * @param pointUnits 积分最小单位数，100 单位为 1 积分
 * @param businessType 普通、秒杀、拼团、砍价或积分兑换等交易类型
 * @param expiresAt 凭证、活动资格或记录的失效时间
 * @param groupId 拼团单 ID
 * @param bargainId 砍价单 ID
 */
public record MarketingOrderSource(
    /** 活动参与资格记录 ID。 */
    Long participationId,
    /** 关联营销活动 ID。 */
    Long activityId,
    /** 活动商品范围记录 ID，不是 SKU ID。 */
    Long activitySkuId,
    /** 所属店铺 ID。 */
    Long shopId,
    /** 商品（SPU）ID。 */
    Long productId,
    /** 商品规格（SKU）ID。 */
    Long skuId,
    /** 商品件数。 */
    int quantity,
    /** 活动参与资格对应的现金应付总额，单位元。 */
    BigDecimal cashTotal,
    /** 本单或本店应付的积分最小单位数；100 单位为 1 积分。 */
    long pointUnits,
    /** 交易类型：NORMAL 普通、FLASH 秒杀、GROUP 拼团、BARGAIN 砍价、POINTS 积分兑换。 */
    String businessType,
    /** 有效截止时间。 */
    LocalDateTime expiresAt,
    /** 拼团团实例 ID。 */
    Long groupId,
    /** 砍价实例 ID。 */
    Long bargainId
) {
}
