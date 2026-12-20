package com.shiwushop.member.mapper;

import com.shiwushop.member.model.*;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 持久化会员账户、等级历史、成长账本、积分批次和奖励任务。 */
public interface MemberMapper {
    /** 按用户、订单、奖励类型和状态分页查询管理员可见的权益任务。 */
    @Select("""
            SELECT task.id,item.order_id,task.order_item_id,task.reward_kind,task.status,task.eligible_at,
                   task.credited_growth_amount,task.credited_point_units,task.exclusion_reason,
                   task.user_id,task.rule_version,task.next_attempt_at,task.last_error_code
            FROM member_reward_tasks task JOIN order_items item ON item.id=task.order_item_id
            WHERE (#{userId} IS NULL OR task.user_id=#{userId}) AND (#{afterId} IS NULL OR task.id<#{afterId})
              AND (#{kind} IS NULL OR task.reward_kind=#{kind}) AND (#{status} IS NULL OR task.status=#{status})
              AND (#{orderId} IS NULL OR item.order_id=#{orderId})
            ORDER BY task.id DESC LIMIT #{limit}
            """)
    List<AdminRewardTaskView> adminRewardTasks(@Param("userId") Long userId, @Param("afterId") Long afterId,
                                               @Param("kind") String kind, @Param("status") String status,
                                               @Param("orderId") Long orderId, @Param("limit") int limit);

    /** 加锁读取奖励任务的当前状态、执行时间和租约。 */
    @Select("SELECT id,status,eligible_at,next_attempt_at,claim_until FROM member_reward_tasks WHERE id=#{id} FOR UPDATE")
    MemberTaskControl lockTask(Long id);

    /** 重设任务的状态及执行时间，并清理认领信息。 */
    @Update("""
            UPDATE member_reward_tasks SET status=#{state},next_attempt_at=#{next},claim_token=NULL,claim_until=NULL
            WHERE id=#{id}
            """)
    void retryTask(@Param("id") Long id, @Param("state") String state, @Param("next") LocalDateTime next);

    /** 登记管理员重试权益任务的原因及原状态。 */
    @Insert("""
            INSERT INTO audit_events(actor_user_id,action,target_type,target_id,summary,occurred_at)
            VALUES(#{actor},CONCAT('MEMBER_REWARD_RETRY_FROM_',#{oldState}),'MEMBER_REWARD_TASK',#{taskId},#{reason},#{now})
            """)
    void auditTaskRetry(@Param("actor") Long actor, @Param("taskId") Long taskId, @Param("oldState") String oldState,
                        @Param("reason") String reason, @Param("now") LocalDateTime now);

    /** 按用户、批次状态和游标查询积分批次。 */
    @Select("""
            SELECT * FROM member_point_lots WHERE user_id=#{userId} AND (#{afterId} IS NULL OR id<#{afterId})
              AND (#{status} IS NULL OR
                CASE WHEN expires_at<=#{now} AND available_units>0 AND held_units=0 THEN 'EXPIRED' ELSE status END=#{status})
            ORDER BY id DESC LIMIT #{limit}
            """)
    List<MemberPointLot> pointLots(@Param("userId") Long userId, @Param("afterId") Long afterId,
                                   @Param("status") String status, @Param("now") LocalDateTime now,
                                   @Param("limit") int limit);

    /** 按用户、订单、状态和游标查询会员权益任务。 */
    @Select("""
            SELECT task.id,item.order_id,task.order_item_id,task.reward_kind,task.status,task.eligible_at,
                   task.credited_growth_amount,task.credited_point_units,task.exclusion_reason
            FROM member_reward_tasks task JOIN order_items item ON item.id=task.order_item_id
            WHERE task.user_id=#{userId} AND (#{afterId} IS NULL OR task.id<#{afterId})
              AND (#{kind} IS NULL OR task.reward_kind=#{kind}) AND (#{status} IS NULL OR task.status=#{status})
              AND (#{orderId} IS NULL OR item.order_id=#{orderId})
            ORDER BY task.id DESC LIMIT #{limit}
            """)
    List<MemberRewardTaskView> rewardTaskViews(@Param("userId") Long userId, @Param("afterId") Long afterId,
                                               @Param("kind") String kind, @Param("status") String status,
                                               @Param("orderId") Long orderId, @Param("limit") int limit);

    /** 列出启用的公开等级及其升级和月券规则。 */
    @Select("""
            SELECT level_code AS code,level_name AS name,min_growth_amount,monthly_coupon_count,
                   coupon_face_amount AS monthly_coupon_face_amount,coupon_threshold_amount AS monthly_coupon_threshold_amount
            FROM membership_levels WHERE enabled=1 ORDER BY rank_no
            """)
    List<com.shiwushop.member.vo.MemberLevelVO> publicLevels();

    /** 按等级代码加锁读取等级配置。 */
    @Select("""
            SELECT level_code AS code,level_name AS name,min_growth_amount,monthly_coupon_count,
              coupon_face_amount AS monthly_coupon_face_amount,coupon_threshold_amount AS monthly_coupon_threshold_amount
            FROM membership_levels WHERE level_code=#{code} FOR UPDATE
            """)
    com.shiwushop.member.vo.MemberLevelVO lockLevel(String code);

    /** 按用户 ID 查询会员账户余额和等级。 */
    @Select("SELECT * FROM member_accounts WHERE user_id=#{userId}")
    MemberAccount account(Long userId);

    /** 判断指定用户是否存在。 */
    @Select("SELECT EXISTS(SELECT 1 FROM users WHERE id=#{userId})")
    boolean userExists(Long userId);

    /** 汇总当前用户已到期的可用积分。 */
    @Select("SELECT COALESCE(SUM(available_units),0) FROM member_point_lots WHERE user_id=#{userId} AND expires_at<=#{now}")
    long expiredAvailableUnits(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    /** 分批列出尚无会员账户的用户 ID。 */
    @Select("SELECT u.id FROM users u LEFT JOIN member_accounts a ON a.user_id=u.id WHERE a.user_id IS NULL ORDER BY u.id LIMIT 50")
    List<Long> uninitializedUsers();

    /** 分批列出仍有已到期可用积分批次的用户 ID。 */
    @Select("SELECT DISTINCT user_id FROM member_point_lots WHERE status='ACTIVE' AND expires_at<=#{now} AND available_units>0 ORDER BY user_id LIMIT 50")
    List<Long> usersWithExpiredPoints(LocalDateTime now);

    /** 汇总用户尚未入账的成长值，扣除相关退款。 */
    @Select("""
            SELECT COALESCE(SUM(COALESCE(item.payable_amount,item.line_amount)-COALESCE((SELECT SUM(ai.refund_amount)
              FROM after_sale_items ai JOIN after_sale_cases ac ON ac.id=ai.case_id
              WHERE ai.order_item_id=item.id AND ac.status='REFUNDED'),0)),0)
            FROM member_reward_tasks task JOIN order_items item ON item.id=task.order_item_id
            JOIN orders o ON o.id=item.order_id WHERE task.user_id=#{userId} AND task.reward_kind='GROWTH'
              AND task.status IN ('WAIT_RECEIPT','WAIT_AFTERSALE','READY') AND o.status='PAID'
            """)
    BigDecimal pendingGrowth(Long userId);

    /** 按用户、订单和游标查询成长流水。 */
    @Select("""
            SELECT * FROM member_growth_entries WHERE user_id=#{userId} AND (#{beforeId} IS NULL OR id<#{beforeId})
              AND (#{orderId} IS NULL OR order_item_id IN (SELECT id FROM order_items WHERE order_id=#{orderId}))
            ORDER BY id DESC LIMIT #{limit}
            """)
    List<MemberGrowthEntry> growthEntries(@Param("userId") Long userId, @Param("beforeId") Long beforeId,
                                          @Param("limit") int limit, @Param("orderId") Long orderId);

    /** 按用户、订单和游标查询积分流水。 */
    @Select("""
            SELECT * FROM member_point_entries WHERE user_id=#{userId} AND (#{beforeId} IS NULL OR id<#{beforeId})
              AND (#{orderId} IS NULL OR order_id=#{orderId}) ORDER BY id DESC LIMIT #{limit}
            """)
    List<MemberPointEntry> pointEntries(@Param("userId") Long userId, @Param("beforeId") Long beforeId,
                                        @Param("limit") int limit, @Param("orderId") Long orderId);

    /** 按生效时间查询用户在指定时点的等级。 */
    @Select("SELECT to_level_code FROM member_level_changes WHERE user_id=#{userId} AND effective_at<=#{at} ORDER BY effective_at DESC,id DESC LIMIT 1")
    String levelAt(@Param("userId") Long userId, @Param("at") LocalDateTime at);

    /** 按到期时间和 ID 顺序锁定已到期且仍有余额的积分批次。 */
    @Select("SELECT * FROM member_point_lots WHERE user_id=#{userId} AND available_units>0 AND expires_at<=#{now} ORDER BY expires_at,id FOR UPDATE")
    List<MemberPointLot> expiredLots(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    /** 查找符合时间、状态及认领条件的待处理权益任务。 */
    @Select("""
            SELECT task.id AS task_id,item.order_id FROM member_reward_tasks task
            JOIN order_items item ON item.id=task.order_item_id
            JOIN orders o ON o.id=item.order_id
            WHERE task.status IN ('WAIT_PAYMENT','WAIT_RECEIPT','READY','WAIT_AFTERSALE')
              AND task.next_attempt_at<=#{now} AND (task.claim_until IS NULL OR task.claim_until<=#{now})
              AND o.status='PAID'
              AND (task.reward_kind='POINTS' OR (o.fully_received_at IS NOT NULL AND o.fully_received_at<=#{receiptBefore}))
            ORDER BY task.next_attempt_at,task.id LIMIT 50
            """)
    List<com.shiwushop.member.dto.RewardTaskCandidate> pending(@Param("now") LocalDateTime now,
                                                               @Param("receiptBefore") LocalDateTime receiptBefore);

    /** 为符合条件的权益任务登记认领令牌和租约。 */
    @Update("""
            UPDATE member_reward_tasks SET claim_token=#{token},claim_until=#{until}
            WHERE id=#{id} AND status IN ('WAIT_PAYMENT','WAIT_RECEIPT','READY','WAIT_AFTERSALE')
              AND next_attempt_at<=#{now} AND (claim_until IS NULL OR claim_until<=#{now})
            """)
    int claim(@Param("id") Long id, @Param("token") String token, @Param("now") LocalDateTime now,
              @Param("until") LocalDateTime until);

    /** 检查令牌匹配且尚未到期的任务认领。 */
    @Select("SELECT COUNT(*) FROM member_reward_tasks WHERE id=#{id} AND claim_token=#{token} AND claim_until>#{now}")
    int ownsClaim(@Param("id") Long id, @Param("token") String token, @Param("now") LocalDateTime now);

    /** 按认领令牌释放任务并登记下次重试时间和错误码。 */
    @Update("""
            UPDATE member_reward_tasks SET claim_token=NULL,claim_until=NULL,next_attempt_at=#{retry},last_error_code=#{error}
            WHERE id=#{id} AND claim_token=#{token}
            """)
    void release(@Param("id") Long id, @Param("token") String token, @Param("retry") LocalDateTime retry,
                 @Param("error") String error);

    /** 按成长值门槛查询启用等级，供账户升降级使用。 */
    @Select("SELECT level_code,min_growth_amount FROM membership_levels WHERE enabled=1 ORDER BY min_growth_amount")
    List<MembershipLevel> levels();

    /** 按规则生效时间初始化普通会员账户，重复初始化保持原数据。 */
    @Insert("""
            INSERT INTO member_accounts(user_id,level_code,joined_at,reward_start_at)
            SELECT id,'ORDINARY',GREATEST(created_at,#{start}),#{start} FROM users WHERE id=#{userId}
            ON DUPLICATE KEY UPDATE user_id=member_accounts.user_id
            """)
    void initialize(@Param("userId") Long userId, @Param("start") LocalDateTime start);

    /** 按用户 ID 加锁读取会员账户。 */
    @Select("SELECT * FROM member_accounts WHERE user_id=#{userId} FOR UPDATE")
    MemberAccount lockAccount(Long userId);

    /** 已持有会员账户行锁，每条新流水仍使账户版本递增一次。 */
    @Update("""
            UPDATE member_accounts SET level_code=#{account.levelCode},growth_amount=#{account.growthAmount},
            available_point_units=#{account.availablePointUnits},held_point_units=#{account.heldPointUnits},
            point_debt_units=#{account.pointDebtUnits},version=version+#{changes} WHERE user_id=#{account.userId}
            """)
    int updateAccount(@Param("account") MemberAccount account, @Param("changes") int changes);

    /** 已有初始历史不再执行重复插入，避免争用自增索引。 */
    @Select("SELECT EXISTS(SELECT 1 FROM member_level_changes WHERE operation_key=CONCAT('MEMBER_INIT:',#{userId}))")
    boolean hasInitialHistory(Long userId);

    /** 为新会员补记普通等级的初始历史。 */
    @Insert("""
            INSERT INTO member_level_changes(user_id,to_level_code,effective_at,operation_key)
            VALUES(#{userId},'ORDINARY',#{joinedAt},CONCAT('MEMBER_INIT:',#{userId}))
            ON DUPLICATE KEY UPDATE id=member_level_changes.id
            """)
    void initializeHistory(MemberAccount account);

    record InitialTask(Long itemId, String kind, String status, String reason) {
    }

    /** 下单时按明细顺序成对写入积分和成长任务。 */
    @Insert("""
            <script>
            INSERT INTO member_reward_tasks(user_id,order_item_id,reward_kind,status,exclusion_reason,next_attempt_at,rule_version)
            VALUES
            <foreach collection="tasks" item="task" separator=",">
              (#{userId},#{task.itemId},#{task.kind},#{task.status},#{task.reason},#{now},1)
            </foreach>
            </script>
            """)
    int insertTasks(@Param("userId") Long userId, @Param("tasks") List<InitialTask> tasks,
                    @Param("now") LocalDateTime now);

    @MapKey("orderItemId")
    @Select("""
            <script>
            SELECT id,user_id,order_item_id,reward_kind,status,credited_growth_amount,credited_point_units,eligible_at
            FROM member_reward_tasks WHERE reward_kind=#{kind} AND order_item_id IN
            <foreach collection="itemIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY order_item_id FOR UPDATE
            </script>
            """)
    Map<Long, MemberRewardTask> lockTasks(@Param("itemIds") List<Long> itemIds, @Param("kind") String kind);

    /** 将任务标记为已记账并写入实际发放金额或积分。 */
    @Update("""
            UPDATE member_reward_tasks SET status='APPLIED',eligible_at=#{at},credited_growth_amount=#{growth},
            credited_point_units=#{points},last_error_code=NULL,claim_token=NULL,claim_until=NULL
            WHERE id=#{id}
            """)
    void applied(@Param("id") Long id, @Param("at") LocalDateTime at,
                 @Param("growth") BigDecimal growth, @Param("points") long points);

    /** 以全额退款为由排除奖励任务并释放认领。 */
    @Update("""
            <script>
            UPDATE member_reward_tasks SET status='EXCLUDED',exclusion_reason='FULL_REFUND',claim_token=NULL,claim_until=NULL
            WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int excludeRefund(@Param("ids") List<Long> ids);

    @Update("""
            <script>
            UPDATE member_reward_tasks t JOIN member_growth_entries e
              ON e.operation_key=CONCAT('ORDER_GROWTH:',t.order_item_id) AND e.user_id=t.user_id
            SET t.status='APPLIED',t.eligible_at=#{at},t.credited_growth_amount=e.delta_amount,t.credited_point_units=0,
                t.last_error_code=NULL,t.claim_token=NULL,t.claim_until=NULL
            WHERE t.reward_kind='GROWTH' AND t.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int applyGrowth(@Param("ids") List<Long> ids, @Param("at") LocalDateTime at);

    /** 按订单收齐时间加七天设置成长任务的入账时间。 */
    @Update("""
            UPDATE member_reward_tasks task JOIN order_items item ON item.id=task.order_item_id
            JOIN orders o ON o.id=item.order_id
            SET task.eligible_at=DATE_ADD(o.fully_received_at,INTERVAL 7 DAY),
                task.next_attempt_at=DATE_ADD(o.fully_received_at,INTERVAL 7 DAY),task.status='READY'
            WHERE item.order_id=#{orderId} AND task.reward_kind='GROWTH' AND task.status='WAIT_RECEIPT'
              AND o.fully_received_at IS NOT NULL
            """)
    void receipt(Long orderId);

    /** 只更新已经加锁、仍待入账的成长任务。 */
    @Update("""
            <script>
            UPDATE member_reward_tasks SET status='WAIT_AFTERSALE',next_attempt_at=#{retryAt},claim_token=NULL,claim_until=NULL
            WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    void waitAfterSale(@Param("ids") List<Long> ids, @Param("retryAt") LocalDateTime retryAt);

    @MapKey("sourceKey")
    @Select("""
            <script>
            SELECT * FROM member_point_lots WHERE source_key IN
            <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
            ORDER BY source_key FOR UPDATE
            </script>
            """)
    Map<String, MemberPointLot> lockRewardLots(@Param("keys") List<String> keys);

    /** 按积分来源键加锁读取对应批次。 */
    @Select("SELECT * FROM member_point_lots WHERE source_key=#{key} FOR UPDATE")
    MemberPointLot lot(String key);

    /** 保存积分批次的发放量、可用量和到期时间。 */
    @Insert("""
            INSERT INTO member_point_lots(user_id,source_key,order_item_id,issued_units,available_units,debt_offset_units,
            earned_at,expires_at,status) VALUES(#{userId},#{sourceKey},#{orderItemId},#{issuedUnits},#{availableUnits},
            #{debtOffsetUnits},#{earnedAt},#{expiresAt},#{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insertLot(MemberPointLot lot);

    /** 写回积分批次的可用、占用、已消费、过期及冲回数量。 */
    @Update("""
            UPDATE member_point_lots SET available_units=#{availableUnits},held_units=#{heldUnits},spent_units=#{spentUnits},
            expired_units=#{expiredUnits},reversed_units=#{reversedUnits},debt_offset_units=#{debtOffsetUnits},status=#{status}
            WHERE id=#{id}
            """)
    void updateLot(MemberPointLot lot);

    /** 写入积分变更、变更后余额及业务或人工依据。 */
    @Insert("""
            INSERT INTO member_point_entries(user_id,event_kind,operation_key,order_id,after_sale_case_id,
            available_delta,held_delta,debt_delta,available_after,held_after,debt_after,actor_user_id,reason,evidence_reference)
            VALUES(#{userId},#{eventKind},#{operationKey},#{orderId},#{afterSaleCaseId},#{availableDelta},#{heldDelta},
            #{debtDelta},#{availableAfter},#{heldAfter},#{debtAfter},#{actorUserId},#{reason},#{evidenceReference})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insertPointEntry(MemberPointEntry entry);

    /** 按操作键加锁读取已存在的积分流水 ID。 */
    @Select("SELECT id FROM member_point_entries WHERE operation_key=#{key} FOR UPDATE")
    Long pointEntryId(String key);

    /** 按操作键加锁读取已存在的积分流水。 */
    @Select("SELECT * FROM member_point_entries WHERE operation_key=#{key} FOR UPDATE")
    MemberPointEntry pointEntry(String key);

    /** 按到期时间和 ID 顺序锁定未到期且有余额的批次。 */
    @Select("SELECT * FROM member_point_lots WHERE user_id=#{userId} AND available_units>0 AND expires_at>#{now} ORDER BY expires_at,id FOR UPDATE")
    List<MemberPointLot> availableLots(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    /** 记录积分流水在指定批次上的分摊数量和类型。 */
    @Insert("""
            INSERT INTO member_point_allocations(entry_id,lot_id,allocation_kind,units)
            VALUES(#{entryId},#{lotId},#{kind},#{units})
            """)
    void allocate(@Param("entryId") Long entryId, @Param("lotId") Long lotId,
                  @Param("kind") String kind, @Param("units") long units);

    // 写路径持有账户锁后读取最新账本，不能沿用鉴权建立的旧一致性快照。
    /** 按操作键加锁读取已存在的成长流水。 */
    @Select("SELECT * FROM member_growth_entries WHERE operation_key=#{key} FOR UPDATE")
    MemberGrowthEntry growthEntry(String key);

    /** 按 ID 加锁读取成长流水。 */
    @Select("SELECT * FROM member_growth_entries WHERE id=#{id} FOR UPDATE")
    MemberGrowthEntry growthEntryById(Long id);

    /** 写入管理员调整会员权益的审计记录。 */
    @Insert("""
            INSERT INTO audit_events(actor_user_id,action,target_type,target_id,summary,occurred_at)
            VALUES(#{actor},#{action},'MEMBER',#{userId},#{summary},#{now})
            """)
    void auditAdjustment(@Param("actor") Long actor, @Param("userId") Long userId, @Param("action") String action,
                         @Param("summary") String summary, @Param("now") LocalDateTime now);

    /** 按来源成长流水汇总已冲回或人工扣减的金额。 */
    @Select("SELECT COALESCE(-SUM(delta_amount),0) FROM member_growth_entries WHERE source_entry_id=#{sourceId} AND delta_amount<0 FOR UPDATE")
    BigDecimal reversedGrowth(Long sourceId);

    record GrowthSource(Long itemId, Long sourceId, BigDecimal earned, BigDecimal reversed) {
    }

    /** 退款与人工扣减共享来源。在账户锁内读取尚未处理本次退款的原流水和累计扣减。 */
    @MapKey("itemId")
    @Select("""
            <script>
            SELECT e.order_item_id item_id, e.id source_id, e.delta_amount earned,
                   (SELECT COALESCE(-SUM(r.delta_amount),0) FROM member_growth_entries r
                    WHERE r.source_entry_id=e.id AND r.delta_amount &lt; 0 FOR UPDATE) reversed
            FROM member_growth_entries e
            WHERE e.operation_key IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">
                CONCAT('ORDER_GROWTH:',#{id})
            </foreach>
              AND NOT EXISTS (SELECT 1 FROM member_growth_entries f
                              WHERE f.operation_key=CONCAT('REFUND_GROWTH:',#{caseId},':',e.order_item_id) FOR UPDATE)
            ORDER BY e.order_item_id FOR UPDATE
            </script>
            """)
    Map<Long, GrowthSource> lockGrowthSources(@Param("ids") List<Long> ids, @Param("caseId") Long caseId);

    @Insert("""
            <script>
            INSERT INTO member_growth_entries(user_id,order_item_id,after_sale_case_id,source_entry_id,event_kind,
            operation_key,delta_amount,balance_after,old_level_code,new_level_code,actor_user_id,reason,evidence_reference)
            VALUES
            <foreach collection="entries" item="e" separator=",">
              (#{e.userId},#{e.orderItemId},#{e.afterSaleCaseId},#{e.sourceEntryId},#{e.eventKind},
               #{e.operationKey},#{e.deltaAmount},#{e.balanceAfter},#{e.oldLevelCode},#{e.newLevelCode},
               #{e.actorUserId},#{e.reason},#{e.evidenceReference})
            </foreach>
            </script>
            """)
    @Options(useGeneratedKeys = true, keyProperty = "entries.id")
    int insertGrowthEntries(@Param("entries") List<MemberGrowthEntry> entries);

    /** 按实际写入的流水顺序关联等级变更，避免用首个自增 ID 推算中间行。 */
    @Insert("""
            <script>
            INSERT INTO member_level_changes(user_id,from_level_code,to_level_code,effective_at,operation_key,growth_entry_id)
            SELECT user_id,old_level_code,new_level_code,#{at},operation_key,id
            FROM member_growth_entries WHERE operation_key IN
            <foreach collection="keys" item="key" open="(" separator="," close=")">#{key}</foreach>
            ORDER BY id
            </script>
            """)
    int levelChanges(@Param("keys") List<String> keys, @Param("at") LocalDateTime at);
}
