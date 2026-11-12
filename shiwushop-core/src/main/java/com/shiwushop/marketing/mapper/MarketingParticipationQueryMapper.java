package com.shiwushop.marketing.mapper;

import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

/** 读取用户营销参与及积分兑换的历史记录。 */
public interface MarketingParticipationQueryMapper {
    /**
     * @param id 活动参与记录 ID
     * @param type 活动参与记录的类型代码
     * @param activityId 营销活动 ID
     * @param activitySkuId 活动 SKU ID
     * @param orderId 订单 ID
     * @param groupId 拼团单 ID
     * @param bargainId 砍价单 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param status 活动参与记录当前的状态
     * @param expiresAt 凭证、活动资格或记录的失效时间
     * @param paidAt 实际支付发生的时间
     */
    record ParticipationRow(Long id, String type, Long activityId, Long activitySkuId, Long orderId,
                            Long groupId, Long bargainId, int quantity, String status,
                            LocalDateTime expiresAt, LocalDateTime paidAt) {
    }

    /**
     * @param orderId 订单 ID
     * @param participationId 营销活动参与记录 ID
     * @param activitySkuId 活动 SKU ID
     * @param spentPointUnits 已消费的积分最小单位数
     * @param returnedPointUnits 已返还的积分最小单位数
     * @param status 积分兑换当前的状态
     * @param createdAt 记录的创建时间
     */
    record RedemptionRow(Long orderId, Long participationId, Long activitySkuId, long spentPointUnits,
                         long returnedPointUnits, String status, LocalDateTime createdAt) {
    }

    /** 按用户、活动类型、状态和游标查询活动参与及其订单关联。 */
    @Select("""
            <script>SELECT p.id,a.activity_type type,s.activity_id,p.activity_sku_id,p.order_id,p.group_id,
              b.id bargain_id,p.quantity,p.status,p.expires_at,p.paid_at
            FROM marketing_participations p JOIN marketing_activity_skus s ON s.id=p.activity_sku_id
            JOIN marketing_activities a ON a.id=s.activity_id
            LEFT JOIN marketing_bargains b ON b.participation_id=p.id
            WHERE p.user_id=#{user}
            <if test='type!=null'>AND a.activity_type=#{type}</if>
            <if test='status!=null'>AND p.status=#{status}</if>
            <if test='afterId!=null'>AND p.id&lt;#{afterId}</if>
            ORDER BY p.id DESC LIMIT #{limit}</script>
            """)
    List<ParticipationRow> participations(@Param("user") long user, @Param("type") String type,
                                          @Param("status") String status, @Param("afterId") Long afterId,
                                          @Param("limit") int limit);

    /** 按用户、状态和游标查询积分兑换订单与积分扣退记录。 */
    @Select("""
            <script>SELECT order_id,participation_id,activity_sku_id,spent_point_units,returned_point_units,
              status,created_at FROM point_redemptions WHERE user_id=#{user}
            <if test='status!=null'>AND status=#{status}</if>
            <if test='afterId!=null'>AND order_id&lt;#{afterId}</if>
            ORDER BY order_id DESC LIMIT #{limit}</script>
            """)
    List<RedemptionRow> redemptions(@Param("user") long user, @Param("status") String status,
                                    @Param("afterId") Long afterId, @Param("limit") int limit);
}
