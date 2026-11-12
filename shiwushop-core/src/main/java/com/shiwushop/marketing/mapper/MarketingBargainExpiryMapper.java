package com.shiwushop.marketing.mapper;

import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

/** 定位到期砍价单并更新参与状态和发起名额。 */
public interface MarketingBargainExpiryMapper {
    /**
     * @param status 活动参与记录当前的状态
     * @param orderId 订单 ID
     */
    record Participation(String status, Long orderId) {
    }

    /**
     * @param skuId 商品 SKU ID
     * @param activityCode 营销活动编号
     */
    record Scope(Long skuId, String activityCode) {
    }

    /** 查询助力期限或达标购买期限已到的砍价单。 */
    @Select("""
            SELECT id FROM marketing_bargains WHERE
              (status='ACTIVE' AND help_expires_at<=#{now})
              OR (status='QUALIFIED' AND purchase_expires_at<=#{now})
            ORDER BY id LIMIT 100
            """)
    List<Long> due(LocalDateTime now);

    /** 锁定并读取参与状态和已绑定的订单。 */
    @Select("SELECT status,order_id FROM marketing_participations WHERE id=#{id} FOR UPDATE")
    Participation lockParticipation(long id);

    /** 读取活动 SKU 对应的普通 SKU 和活动编码。 */
    @Select("""
            SELECT s.sku_id,a.activity_code FROM marketing_activity_skus s
            JOIN marketing_activities a ON a.id=s.activity_id WHERE s.id=#{scope}
            """)
    Scope scope(long scope);

    /** 仅在原状态匹配时标记砍价单到期。 */
    @Update("UPDATE marketing_bargains SET status='EXPIRED',version=version+1 " +
            "WHERE id=#{id} AND status=#{previous}")
    int expire(@Param("id") long id, @Param("previous") String previous);

    /** 仅在原状态匹配且未绑定订单时释放活动参与。 */
    @Update("UPDATE marketing_participations SET status='RELEASED' " +
            "WHERE id=#{id} AND order_id IS NULL AND status=#{previous}")
    int releaseParticipation(@Param("id") long id, @Param("previous") String previous);

    /** 为仍有占用的用户归还一个砍价发起名额。 */
    @Update("""
            UPDATE marketing_user_quotas SET reserved_count=reserved_count-1,version=version+1
            WHERE activity_code=#{code} AND user_id=#{user} AND quota_kind='OPEN_BARGAIN'
              AND period_key='ALL' AND reserved_count>=1
            """)
    int releaseOpenQuota(@Param("code") String code, @Param("user") long user);
}
