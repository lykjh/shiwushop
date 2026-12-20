package com.shiwushop.marketing.mapper;

import com.shiwushop.marketing.model.MarketingActivity;
import com.shiwushop.marketing.model.MarketingBudget;
import com.shiwushop.marketing.model.PricingScope;
import com.shiwushop.marketing.model.UserCoupon;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 为报价和锁内结算查询活动价、优惠券、预算及已用额度。 */
public interface MarketingPricingMapper {
    /** 批量读取当前用户指定优惠券的基础记录。 */
    @Select("""
            <script>SELECT * FROM user_coupons WHERE user_id=#{user} AND id IN
            <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> ORDER BY id</script>
            """)
    List<UserCoupon> couponMetadata(@Param("user") Long user, @Param("ids") List<Long> ids);

    /** 读取指定活动的预算和承担比例，按调用选项加锁。 */
    @Select("""
            <script>SELECT id,activity_id,party,shop_id,budget_amount,held_amount,spent_amount,platform_share_bp,agreed_at,version
            FROM marketing_budgets WHERE activity_id IN
            <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>
            ORDER BY id <if test='lock'>FOR UPDATE</if></script>
            """)
    List<MarketingBudget> budgets(@Param("ids") List<Long> ids, @Param("lock") boolean lock);

    /** 已选满减活动先按主键顺序读取，下单时与活动变更互斥。 */
    @Select("""
            <script>SELECT id,activity_type,status,start_at,end_at,eligible_level_codes
            FROM marketing_activities WHERE id IN
            <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>
            ORDER BY id <if test='lock'>FOR SHARE</if></script>
            """)
    List<MarketingActivity> reductions(@Param("ids") List<Long> ids, @Param("lock") boolean lock);

    record Scope(Long activityId, Long skuId) {}

    /** 只读取满减和优惠券与本次购物车的交集，活动价的 SKU 已由 prices 读取。 */
    @Select("""
            <script>SELECT activity_id,sku_id FROM marketing_activity_skus
            WHERE scope_role='SALE' AND activity_id IN
            <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>
            AND sku_id IN
            <foreach collection='skus' item='sku' open='(' separator=',' close=')'>#{sku}</foreach>
            ORDER BY activity_id,sku_id <if test='lock'>FOR SHARE</if></script>
            """)
    List<Scope> scopes(@Param("ids") List<Long> ids, @Param("skus") List<Long> skus, @Param("lock") boolean lock);

    record Tier(Long activityId, Long id, BigDecimal thresholdAmount, BigDecimal reductionAmount) {}

    @Select("""
            <script>SELECT activity_id,id,threshold_amount,reduction_amount FROM marketing_threshold_tiers
            WHERE activity_id IN
            <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>
            ORDER BY activity_id,threshold_amount</script>
            """)
    List<Tier> tiers(@Param("ids") List<Long> ids);

    /** 按 SKU 及会员条件查询匹配的会员价或活动价。 */
    @Select("""
            <script>SELECT a.id activity_id,a.activity_code,a.activity_type,a.eligible_level_codes,s.id activity_sku_id,s.sku_id,
            CASE WHEN a.activity_type='MEMBER_PRICE' THEN p.price ELSE s.activity_price END price,
            s.per_user_limit,s.sales_limit,s.reserved_qty,s.paid_qty
            FROM marketing_activities a JOIN marketing_activity_skus s ON s.activity_id=a.id
            LEFT JOIN marketing_member_prices p ON p.activity_sku_id=s.id AND p.level_code=#{level}
            WHERE a.status IN ('APPROVED','RUNNING') AND a.start_at&lt;=#{now} AND a.end_at>#{now}
            AND a.activity_type IN ('MEMBER_PRICE','LIMITED_PRICE') AND s.scope_role='SALE' AND s.sku_id IN
            <foreach collection='skus' item='sku' open='(' separator=',' close=')'>#{sku}</foreach>
            ORDER BY a.id,s.id <if test='lock'>FOR UPDATE</if></script>
            """)
    List<PricingScope> prices(@Param("skus") List<Long> skus, @Param("level") String level,
                              @Param("now") LocalDateTime now, @Param("lock") boolean lock);

    /** 读取当前用户已生效且未过期的可用券，可按选券范围过滤。 */
    @Select("""
            <script>SELECT c.* FROM user_coupons c
            WHERE c.user_id=#{user} AND c.status='AVAILABLE' AND c.valid_from&lt;=#{now} AND c.expires_at>#{now}
            <if test='selected!=null'>AND c.id IN <foreach collection='selected' item='id' open='(' separator=',' close=')'>#{id}</foreach></if>
            ORDER BY c.id <if test='lock'>FOR UPDATE</if></script>
            """)
    List<UserCoupon> available(@Param("user") Long user, @Param("now") LocalDateTime now, @Param("lock") boolean lock,
                               @Param("selected") List<Long> selected);

    record UsedQuota(String activityCode, long used) {}

    /** 购买额度跨版本共用，按活动码顺序锁定。未建额度的活动按零计算。 */
    @Select("""
            <script>SELECT activity_code,reserved_count+consumed_count AS used FROM marketing_user_quotas
            WHERE user_id=#{user} AND quota_kind='BUY' AND period_key='ALL' AND activity_code IN
            <foreach collection='codes' item='code' open='(' separator=',' close=')'>#{code}</foreach>
            ORDER BY activity_code <if test='lock'>FOR UPDATE</if></script>
            """)
    List<UsedQuota> usedQuotas(@Param("codes") List<String> codes, @Param("user") Long user,
                               @Param("lock") boolean lock);
}
