package com.shiwushop.marketing.mapper;

import com.shiwushop.marketing.model.*;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

/** 保存发券义务、买家券、领券额度和兑换码。 */
public interface MarketingCouponMapper {
    /** 按发放顺序加锁读取本次发放产生的券。 */
    @Select("SELECT c.*,a.name FROM user_coupons c JOIN marketing_activities a ON a.id=c.activity_id WHERE c.grant_id=#{id} ORDER BY c.ordinal_no FOR UPDATE")
    List<UserCoupon> lockGrantCoupons(Long id);

    /** 按 ID 加锁读取用户券。 */
    @Select("SELECT * FROM user_coupons WHERE id=#{id} FOR UPDATE")
    UserCoupon lockCoupon(Long id);

    /** 列出到期可用券和仍需释放预算的已用券。 */
    @Select("""
            SELECT c.id FROM user_coupons c WHERE c.expires_at<=#{now} AND (c.status='AVAILABLE'
                OR (c.status='USED' AND EXISTS (SELECT 1 FROM marketing_budget_holds h WHERE h.source_kind='COUPON'
                    AND h.source_id=c.id AND h.held_amount>0))) ORDER BY c.id LIMIT 100
            """)
    List<Long> expired(LocalDateTime now);

    /** 将指定用户券标为已过期。 */
    @Update("UPDATE user_coupons SET status='EXPIRED' WHERE id=#{id}")
    void expire(Long id);

    /** 按用户、来源类型和来源键加锁查询发券义务。 */
    @Select("SELECT * FROM marketing_coupon_grants WHERE user_id=#{user} AND source_kind=#{kind} AND source_key=#{key} FOR UPDATE")
    CouponGrant source(@Param("user") Long user, @Param("kind") String kind, @Param("key") String key);

    /** 按操作者、活动和请求键加锁查询补偿发券义务。 */
    @Select("SELECT * FROM marketing_coupon_grants WHERE actor_user_id=#{actor} AND activity_id=#{activity} AND source_key=#{key} FOR UPDATE")
    CouponGrant compensation(@Param("actor") Long actor, @Param("activity") Long activity, @Param("key") String key);

    /** 登记发券义务及冻结的面额、门槛和来源信息。 */
    @Insert("""
            INSERT INTO marketing_coupon_grants(user_id,activity_id,source_kind,source_key,benefit_month,eligible_level_code,
              entitled_count,face_amount,threshold_amount,expires_at,status,next_attempt_at,code_id,request_hash,actor_user_id,reason,evidence_reference)
            VALUES(#{userId},#{activityId},#{sourceKind},#{sourceKey},#{benefitMonth},#{eligibleLevelCode},#{entitledCount},
              #{faceAmount},#{thresholdAmount},#{expiresAt},#{status},#{nextAttemptAt},#{codeId},#{requestHash},#{actorUserId},#{reason},#{evidenceReference})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insertGrant(CouponGrant grant);

    /** 按 ID 加锁查询发券义务。 */
    @Select("SELECT * FROM marketing_coupon_grants WHERE id=#{id} FOR UPDATE")
    CouponGrant lockGrant(Long id);

    /** 将义务标为已发放并清理错误与认领信息。 */
    @Update("UPDATE marketing_coupon_grants SET status='GRANTED',error_code=NULL,claim_token=NULL,claim_until=NULL WHERE id=#{id}")
    void granted(Long id);

    /** 仅在总发放量不超过活动上限时累加已发行数量。 */
    @Update("UPDATE marketing_coupon_rules SET issued_count=issued_count+#{count} WHERE activity_id=#{activity} AND issued_count+#{count}<=issue_limit")
    int issue(@Param("activity") Long activity, @Param("count") int count);

    /** 为用户初始化跨活动版本共用的领券额度记录。 */
    @Insert("""
            INSERT INTO marketing_user_quotas(activity_id,activity_code,user_id,quota_kind,period_key)
            VALUES(#{activity},#{code},#{user},'COUPON_CLAIM','ALL') ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)
            """)
    void initializeQuota(@Param("activity") Long activity, @Param("code") String code, @Param("user") Long user);

    /** 在个人额度允许时累加已领数量。 */
    @Update("""
            UPDATE marketing_user_quotas SET activity_id=#{activity},consumed_count=consumed_count+#{count},version=version+1
            WHERE activity_code=#{code} AND user_id=#{user} AND quota_kind='COUPON_CLAIM' AND period_key='ALL'
            AND consumed_count+#{count}<=#{limit}
            """)
    int consumeQuota(@Param("activity") Long activity, @Param("code") String code, @Param("user") Long user,
                     @Param("count") int count, @Param("limit") int limit);

    /** 写入用户券及其所属发券义务。 */
    @Insert("""
            INSERT INTO user_coupons(grant_id,ordinal_no,user_id,activity_id,face_amount,threshold_amount,valid_from,expires_at,status)
            VALUES(#{grantId},#{ordinalNo},#{userId},#{activityId},#{faceAmount},#{thresholdAmount},#{validFrom},#{expiresAt},'AVAILABLE')
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insertCoupon(UserCoupon coupon);

    /** 按发放序号读取本次发放产生的券。 */
    @Select("SELECT c.*,a.name FROM user_coupons c JOIN marketing_activities a ON a.id=c.activity_id WHERE c.grant_id=#{id} ORDER BY c.ordinal_no")
    List<UserCoupon> grantCoupons(Long id);

    /** 按用户、状态、店铺和游标查询优惠券。 */
    @Select("""
            <script>SELECT c.*,a.name FROM user_coupons c JOIN marketing_activities a ON a.id=c.activity_id WHERE c.user_id=#{user}
            <if test='afterId!=null'>AND c.id &lt; #{afterId}</if>
            <if test='status!=null'>AND (CASE WHEN c.status='AVAILABLE' AND c.expires_at&lt;=#{now} THEN 'EXPIRED' ELSE c.status END)=#{status}</if>
            <if test='shop!=null'>AND EXISTS(SELECT 1 FROM marketing_budgets b WHERE b.activity_id=c.activity_id AND b.shop_id=#{shop})</if>
            ORDER BY c.id DESC LIMIT #{limit}</script>
            """)
    List<UserCoupon> coupons(@Param("user") Long user, @Param("afterId") Long afterId, @Param("status") String status,
                             @Param("shop") Long shop, @Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 按用户、来源和游标查询发券记录。 */
    @Select("""
            <script>SELECT * FROM marketing_coupon_grants WHERE user_id=#{user}
            <if test='afterId!=null'>AND id &lt; #{afterId}</if><if test='kind!=null'>AND source_kind=#{kind}</if>
            ORDER BY id DESC LIMIT #{limit}</script>
            """)
    List<CouponGrant> grants(@Param("user") Long user, @Param("afterId") Long afterId, @Param("kind") String kind,
                             @Param("limit") int limit);

    /** 通过兑换码摘要定位对应记录。 */
    @Select("SELECT * FROM marketing_coupon_codes WHERE code_hash=#{hash}")
    CouponCode code(byte[] hash);

    /** 只为有效、未过期且仍有次数的兑换码原子增加一次兑换。 */
    @Update("""
            UPDATE marketing_coupon_codes SET redeemed_count=redeemed_count+1
            WHERE id=#{id} AND status='ACTIVE' AND expires_at>#{now} AND redeemed_count<max_redemptions
            """)
    int consumeCode(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** 按 ID 加锁读取兑换码。 */
    @Select("SELECT * FROM marketing_coupon_codes WHERE id=#{id} FOR UPDATE")
    CouponCode lockCode(Long id);

    /** 按创建人、活动和请求键加锁读取原批次。 */
    @Select("SELECT * FROM marketing_coupon_codes WHERE creator_user_id=#{actor} AND activity_id=#{activity} AND creation_request_key=#{key} ORDER BY creation_ordinal FOR UPDATE")
    List<CouponCode> batch(@Param("actor") Long actor, @Param("activity") Long activity, @Param("key") String key);

    /** 保存兑换码摘要、发放限制和批次校验信息。 */
    @Insert("""
            INSERT INTO marketing_coupon_codes(activity_id,code_hash,code_kind,max_redemptions,redeemed_count,expires_at,
              status,creator_user_id,creation_request_key,creation_request_hash,creation_ordinal)
            VALUES(#{activityId},#{codeHash},#{codeKind},#{maxRedemptions},0,#{expiresAt},'ACTIVE',#{creatorUserId},
              #{creationRequestKey},#{creationRequestHash},#{creationOrdinal})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insertCode(CouponCode code);

    /** 为指定兑换码增加一次已兑换记录。 */
    @Update("UPDATE marketing_coupon_codes SET redeemed_count=redeemed_count+1 WHERE id=#{id}")
    void redeem(Long id);

    /** 将指定兑换码标记为停用。 */
    @Update("UPDATE marketing_coupon_codes SET status='DISABLED' WHERE id=#{id}")
    void disable(Long id);

    /** 按活动、状态和游标查询兑换码。 */
    @Select("""
            <script>SELECT * FROM marketing_coupon_codes WHERE activity_id=#{activity}
            <if test='afterId!=null'>AND id &lt; #{afterId}</if><if test='status!=null'>AND status=#{status}</if>
            ORDER BY id DESC LIMIT #{limit}</script>
            """)
    List<CouponCode> codes(@Param("activity") Long activity, @Param("afterId") Long afterId,
                           @Param("status") String status, @Param("limit") int limit);

    /** 写入领券、兑换或管理操作的审计记录。 */
    @Insert("""
            INSERT INTO audit_events(actor_user_id,action,target_type,target_id,summary,occurred_at)
            VALUES(#{actor},#{action},#{type},#{id},#{summary},#{now})
            """)
    void audit(@Param("actor") Long actor, @Param("action") String action, @Param("type") String type,
               @Param("id") Long id, @Param("summary") String summary, @Param("now") LocalDateTime now);
}
