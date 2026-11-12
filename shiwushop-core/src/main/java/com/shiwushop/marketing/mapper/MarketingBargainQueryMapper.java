package com.shiwushop.marketing.mapper;

import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 读取砍价详情及用户自己的砍价参与记录。 */
public interface MarketingBargainQueryMapper {
    /**
     * @param id 砍价单 ID
     * @param activityId 营销活动 ID
     * @param activitySkuId 活动 SKU ID
     * @param skuId 商品 SKU ID
     * @param participationId 营销活动参与记录 ID
     * @param orderId 订单 ID
     * @param status 砍价单当前的状态
     * @param startAmount 活动开始时的金额
     * @param targetAmount 活动或调整希望达到的金额
     * @param currentAmount 砍价单当前价格，单位为元
     * @param requiredHelpers 砍价达标所需的有效助力人数
     * @param helpCount 砍价单已接受的有效助力次数
     * @param helpExpiresAt 砍价单停止接受助力的时间
     * @param purchaseExpiresAt 活动参与者允许完成下单的截止时间
     * @param skuStatus SKU 当前的销售状态
     * @param productStatus 商品当前的上架或停售状态
     * @param shopEnabled 关联店铺当前是否启用
     */
    record BargainRow(Long id, Long activityId, Long activitySkuId, Long skuId, Long participationId,
                      Long orderId, String status, BigDecimal startAmount, BigDecimal targetAmount,
                      BigDecimal currentAmount, int requiredHelpers, int helpCount,
                      LocalDateTime helpExpiresAt, LocalDateTime purchaseExpiresAt,
                      String skuStatus, String productStatus, boolean shopEnabled) {
    }

    /** 砍价查询的投影字段，包含商品、SKU 与店铺的可用状态。 */
    String COLUMNS = "b.id,s.activity_id,b.activity_sku_id,s.sku_id,b.participation_id,p.order_id," +
            "b.status,b.start_amount,b.target_amount,b.current_amount,b.required_helpers,b.help_count," +
            "b.help_expires_at,b.purchase_expires_at,k.status sku_status,product.status product_status," +
            "sh.enabled shop_enabled";
    /** 砍价查询共用关联关系，同时核对参与记录的用户及活动 SKU。 */
    String JOINS = " FROM marketing_bargains b JOIN marketing_activity_skus s ON s.id=b.activity_sku_id" +
            " JOIN marketing_participations p ON p.id=b.participation_id AND p.user_id=b.user_id" +
            " AND p.activity_sku_id=b.activity_sku_id" +
            " JOIN skus k ON k.id=s.sku_id JOIN products product ON product.id=k.product_id" +
            " JOIN shops sh ON sh.id=product.shop_id";

    /** 按 ID 查询砍价单及关联活动与商品。 */
    @Select("SELECT " + COLUMNS + JOINS + " WHERE b.id=#{id}")
    BargainRow find(long id);

    /** 按 ID 和用户读取本人发起的砍价单。 */
    @Select("SELECT " + COLUMNS + JOINS + " WHERE b.id=#{id} AND b.user_id=#{user}")
    BargainRow findMine(@Param("id") long id, @Param("user") long user);

    /** 按用户、状态和 ID 游标查询本人发起的砍价单。 */
    @Select("""
            <script>SELECT
            """ + COLUMNS + JOINS + """
             WHERE b.user_id=#{user}
            <if test='status!=null'>AND b.status=#{status}</if>
            <if test='afterId!=null'>AND b.id&lt;#{afterId}</if>
            ORDER BY b.id DESC LIMIT #{limit}</script>
            """)
    List<BargainRow> mine(@Param("user") long user, @Param("status") String status,
                          @Param("afterId") Long afterId, @Param("limit") int limit);
}
