package com.shiwushop.marketing.mapper;

import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 保存砍价发起记录并检查活动范围与发起额度。 */
public interface MarketingBargainStartMapper {
    /**
     * @param activityId 营销活动 ID
     * @param activityCode 营销活动编号
     * @param skuId 商品 SKU ID
     * @param status 砍价单当前的状态
     * @param startAt 活动或业务期间的开始时间
     * @param endAt 活动或业务期间的结束时间
     * @param eligibleLevelCodes 可参与活动或获得权益的会员等级代码列表
     * @param bargainStartPrice 砍价开始时的商品金额
     * @param bargainTargetPrice 砍价达标所需的目标金额
     * @param requiredHelpers 砍价达标所需的有效助力人数
     * @param participationSeconds 活动参与资格的持续时间，单位为秒
     * @param maxOpenSessions 可同时保留的登录会话数上限
     */
    record Scope(Long activityId, String activityCode, Long skuId, String status,
                 LocalDateTime startAt, LocalDateTime endAt, String eligibleLevelCodes,
                 BigDecimal bargainStartPrice, BigDecimal bargainTargetPrice, int requiredHelpers,
                 int participationSeconds, int maxOpenSessions) {
    }

    /**
     * @param id 活动参与记录 ID
     * @param activitySkuId 活动 SKU ID
     * @param requestHash 用于识别同键请求内容的摘要
     */
    record Participation(Long id, Long activitySkuId, byte[] requestHash) {
    }

    /** 按活动 SKU ID 查询对应的普通 SKU ID。 */
    @Select("SELECT sku_id FROM marketing_activity_skus WHERE id=#{scope}")
    Long skuId(long scope);

    /** 加锁读取砍价活动 SKU、价格目标和人数等发起条件。 */
    @Select("""
            SELECT s.activity_id,a.activity_code,s.sku_id,a.status,a.start_at,a.end_at,a.eligible_level_codes,
              s.bargain_start_price,s.bargain_target_price,s.required_helpers,s.participation_seconds,
              s.max_open_sessions
            FROM marketing_activity_skus s JOIN marketing_activities a ON a.id=s.activity_id
            WHERE s.id=#{scope} AND a.activity_type='BARGAIN' AND s.scope_role='SALE' FOR UPDATE
            """)
    Scope lockScope(long scope);

    /** 按用户和请求键查询已有参与及其请求摘要。 */
    @Select("SELECT id,activity_sku_id,request_hash FROM marketing_participations " +
            "WHERE user_id=#{user} AND request_key=#{key}")
    Participation participation(@Param("user") long user, @Param("key") String key);

    /** 按活动参与 ID 查找关联的砍价单 ID。 */
    @Select("SELECT id FROM marketing_bargains WHERE participation_id=#{participation}")
    Long bargainId(long participation);

    /** 统计指定活动 SKU 仍在助力或已达标待下单的砍价单。 */
    @Select("SELECT COUNT(*) FROM marketing_bargains WHERE activity_sku_id=#{scope} " +
            "AND status IN ('ACTIVE','QUALIFIED')")
    int openCount(long scope);

    /** 预留一件商品对应的活动参与并记录有效期。 */
    @Insert("""
            INSERT INTO marketing_participations(activity_sku_id,user_id,request_key,request_hash,quantity,
              status,expires_at)
            VALUES(#{scope},#{user},#{key},#{hash},1,'RESERVED',#{expires})
            """)
    void insertParticipation(@Param("scope") long scope, @Param("user") long user,
                             @Param("key") String key, @Param("hash") byte[] hash,
                             @Param("expires") LocalDateTime expires);

    /** 读取当前数据库连接最近生成的自增 ID。 */
    @Select("SELECT LAST_INSERT_ID()")
    Long lastId();

    /** 初始化用户在该活动下的发起名额记录。 */
    @Insert("""
            INSERT INTO marketing_user_quotas(activity_id,activity_code,user_id,quota_kind,period_key)
            VALUES(#{activity},#{code},#{user},'OPEN_BARGAIN','ALL')
            ON DUPLICATE KEY UPDATE id=id
            """)
    void ensureOpenQuota(@Param("activity") long activity, @Param("code") String code,
                         @Param("user") long user);

    /** 仅在未达发起上限时占用一个名额。 */
    @Update("""
            UPDATE marketing_user_quotas SET reserved_count=reserved_count+1,version=version+1
            WHERE activity_code=#{code} AND user_id=#{user} AND quota_kind='OPEN_BARGAIN'
              AND period_key='ALL' AND reserved_count<1
            """)
    int reserveOpenQuota(@Param("code") String code, @Param("user") long user);

    /** 写入砍价单及起始价、目标价、助力人数和助力截止时间。 */
    @Insert("""
            INSERT INTO marketing_bargains(participation_id,activity_sku_id,user_id,start_amount,target_amount,
              current_amount,required_helpers,status,help_expires_at)
            VALUES(#{participation},#{scope},#{user},#{start},#{target},#{start},#{helpers},'ACTIVE',#{expires})
            """)
    void insertBargain(@Param("participation") long participation, @Param("scope") long scope,
                       @Param("user") long user, @Param("start") BigDecimal start,
                       @Param("target") BigDecimal target, @Param("helpers") int helpers,
                       @Param("expires") LocalDateTime expires);
}
