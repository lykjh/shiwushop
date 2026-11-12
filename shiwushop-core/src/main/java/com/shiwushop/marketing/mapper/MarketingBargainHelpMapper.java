package com.shiwushop.marketing.mapper;

import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 保存助力额度、砍价进度及助力明细。 */
public interface MarketingBargainHelpMapper {
    /**
     * @param id 砍价单 ID
     * @param participationId 营销活动参与记录 ID
     * @param activitySkuId 活动 SKU ID
     * @param userId 用户 ID
     * @param startAmount 活动开始时的金额
     * @param targetAmount 活动或调整希望达到的金额
     * @param currentAmount 砍价单当前价格，单位为元
     * @param requiredHelpers 砍价达标所需的有效助力人数
     * @param helpCount 砍价单已接受的有效助力次数
     * @param status 砍价单当前的状态
     * @param helpExpiresAt 砍价单停止接受助力的时间
     * @param purchaseExpiresAt 活动参与者允许完成下单的截止时间
     */
    record Bargain(Long id, Long participationId, Long activitySkuId, Long userId,
                   BigDecimal startAmount, BigDecimal targetAmount,
                   BigDecimal currentAmount, int requiredHelpers, int helpCount, String status,
                   LocalDateTime helpExpiresAt, LocalDateTime purchaseExpiresAt) {
    }

    /**
     * @param activityId 营销活动 ID
     * @param activityCode 营销活动编号
     * @param dailyHelpLimit 同一用户每天可用的助力次数上限
     */
    record Scope(Long activityId, String activityCode, int dailyHelpLimit) {
    }

    /**
     * @param bargainId 砍价单 ID
     * @param stepNo 当前处理的步骤序号
     * @param decreaseAmount 本次助力砍下的金额
     * @param amountAfter 本次处理后的金额
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     * @param helpedAt 本次助力发生的时间
     * @param targetAmount 活动或调整希望达到的金额
     */
    record Help(Long bargainId, int stepNo, BigDecimal decreaseAmount, BigDecimal amountAfter,
                String requestKey, LocalDateTime helpedAt, BigDecimal targetAmount) {
    }

    /** 锁定砍价单并读取当前金额、人数及截止时间。 */
    @Select("""
            SELECT id,participation_id,activity_sku_id,user_id,start_amount,target_amount,current_amount,required_helpers,
              help_count,status,help_expires_at,purchase_expires_at
            FROM marketing_bargains WHERE id=#{id} FOR UPDATE
            """)
    Bargain lock(long id);

    /** 锁定并读取关联活动参与状态。 */
    @Select("SELECT status FROM marketing_participations WHERE id=#{id} FOR UPDATE")
    String lockParticipation(long id);

    /** 将处于预留状态的参与标记达标并更新购买期限。 */
    @Update("UPDATE marketing_participations SET status='QUALIFIED',expires_at=#{until} " +
            "WHERE id=#{id} AND status='RESERVED'")
    int qualifyParticipation(@Param("id") long id, @Param("until") LocalDateTime until);

    /** 读取助力适用活动的编码和每日助力上限。 */
    @Select("""
            SELECT s.activity_id,a.activity_code,s.daily_help_limit FROM marketing_activity_skus s
            JOIN marketing_activities a ON a.id=s.activity_id WHERE s.id=#{scope}
            """)
    Scope scope(long scope);

    /** 按砍价单和助力人查询已有的助力记录。 */
    @Select("SELECT h.bargain_id,h.step_no,h.decrease_amount,h.amount_after,h.request_key,h.helped_at," +
            "b.target_amount FROM marketing_bargain_helps h JOIN marketing_bargains b ON b.id=h.bargain_id " +
            "WHERE h.bargain_id=#{bargain} AND h.helper_user_id=#{helper}")
    Help help(@Param("bargain") long bargain, @Param("helper") long helper);

    /** 按助力人和请求键查询已有的助力结果。 */
    @Select("SELECT h.bargain_id,h.step_no,h.decrease_amount,h.amount_after,h.request_key,h.helped_at," +
            "b.target_amount FROM marketing_bargain_helps h JOIN marketing_bargains b ON b.id=h.bargain_id " +
            "WHERE h.helper_user_id=#{helper} AND h.request_key=#{key}")
    Help helpByKey(@Param("helper") long helper, @Param("key") String key);

    /** 为用户创建该活动当天的助力额度记录。 */
    @Insert("""
            INSERT INTO marketing_user_quotas(activity_id,activity_code,user_id,quota_kind,period_key)
            VALUES(#{activity},#{code},#{user},'HELP',#{day})
            ON DUPLICATE KEY UPDATE id=id
            """)
    void ensureHelpQuota(@Param("activity") long activity, @Param("code") String code,
                         @Param("user") long user, @Param("day") String day);

    /** 仅在当天额度未用尽时消耗一次助力。 */
    @Update("""
            UPDATE marketing_user_quotas SET consumed_count=consumed_count+1,version=version+1
            WHERE activity_code=#{code} AND user_id=#{user} AND quota_kind='HELP' AND period_key=#{day}
              AND consumed_count<#{cap}
            """)
    int useHelpQuota(@Param("code") String code, @Param("user") long user,
                     @Param("day") String day, @Param("cap") int cap);

    /** 仅在砍价仍进行中且原助力人数匹配时更新金额、人数和购买期限。 */
    @Update("""
            UPDATE marketing_bargains SET current_amount=#{after},help_count=help_count+1,
              status=#{status},purchase_expires_at=#{purchaseUntil},version=version+1
            WHERE id=#{id} AND status='ACTIVE' AND help_count=#{before}
            """)
    int advance(@Param("id") long id, @Param("before") int before, @Param("after") BigDecimal after,
                @Param("status") String status, @Param("purchaseUntil") LocalDateTime purchaseUntil);

    /** 保存一次助力的请求键、金额前后变化和时间。 */
    @Insert("""
            INSERT INTO marketing_bargain_helps(bargain_id,helper_user_id,request_key,step_no,amount_before,
              decrease_amount,amount_after,helped_at)
            VALUES(#{bargain},#{helper},#{key},#{step},#{before},#{decrease},#{after},#{now})
            """)
    void record(@Param("bargain") long bargain, @Param("helper") long helper, @Param("key") String key,
                @Param("step") int step, @Param("before") BigDecimal before,
                @Param("decrease") BigDecimal decrease, @Param("after") BigDecimal after,
                @Param("now") LocalDateTime now);
}
