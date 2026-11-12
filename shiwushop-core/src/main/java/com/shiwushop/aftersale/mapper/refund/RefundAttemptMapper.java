package com.shiwushop.aftersale.mapper.refund;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.aftersale.entity.refund.RefundAttempt;
import com.shiwushop.aftersale.entity.status.RefundAttemptStatus;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.math.BigDecimal;

/** 保存退款尝试、渠道结果及未决退款对账租约。 */
public interface RefundAttemptMapper extends BaseMapper<RefundAttempt> {
    /** 查询指定售后单最新一笔退款尝试。 */
    @Select("SELECT * FROM refund_attempts WHERE case_id=#{caseId} ORDER BY id DESC LIMIT 1")
    RefundAttempt selectLatest(@Param("caseId") Long caseId);

    /** 汇总订单已成功的退款金额。 */
    BigDecimal successfulAmount(@Param("orderId") Long orderId);

    /** 按截止时间分批查询需要核对的未决退款 ID。 */
    List<Long> unresolvedIds(@Param("before") LocalDateTime before, @Param("limit") int limit);

    /** 计算符合条件的最老未决退款等待秒数。 */
    Long oldestUnresolvedSeconds(@Param("before") LocalDateTime before, @Param("now") LocalDateTime now);

    // Claim housekeeping must not reset updated_at, which controls the next reconciliation scan.
    /** 为符合条件的未决退款写入本次对账认领令牌和租约。 */
    @Update("""
            UPDATE refund_attempts SET reconcile_claim_token=#{token}, updated_at=updated_at,
                reconcile_claim_until=DATE_ADD(NOW(3), INTERVAL #{leaseSeconds} SECOND)
            WHERE id=#{id} AND status IN ('PENDING','UNKNOWN')
              AND requested_at <= #{before} AND updated_at <= #{before}
              AND (reconcile_claim_until IS NULL OR reconcile_claim_until <= NOW(3))
            """)
    int claimReconciliation(@Param("id") Long id, @Param("token") String token,
                            @Param("before") LocalDateTime before,
                            @Param("leaseSeconds") long leaseSeconds);

    /** 确认退款的对账令牌匹配且租约仍有效。 */
    @Select("""
            SELECT COUNT(*) FROM refund_attempts WHERE id=#{id} AND reconcile_claim_token=#{token}
              AND reconcile_claim_until > NOW(3)
            """)
    int ownsReconciliation(@Param("id") Long id, @Param("token") String token);

    /** 仅在令牌匹配时释放对账认领。 */
    @Update("""
            UPDATE refund_attempts SET reconcile_claim_token=NULL, reconcile_claim_until=NULL,
                updated_at=updated_at
            WHERE id=#{id} AND reconcile_claim_token=#{token}
            """)
    int releaseReconciliation(@Param("id") Long id, @Param("token") String token);

    /** 按 ID 加锁读取退款尝试。 */
    @Select("SELECT * FROM refund_attempts WHERE id=#{id} FOR UPDATE")
    RefundAttempt selectForUpdate(@Param("id") Long id);

    /** 确认认领有效且退款仍未决后更新核对时间。 */
    @Update("""
            UPDATE refund_attempts SET updated_at=#{now} WHERE id=#{id}
              AND status IN ('PENDING','UNKNOWN') AND reconcile_claim_token=#{token}
              AND reconcile_claim_until > NOW(3)
            """)
    int markCheckedClaimed(@Param("id") Long id, @Param("token") String token,
                           @Param("now") LocalDateTime now);

    /** 更新仍待定或结果未知的退款的核对时间。 */
    @Update("UPDATE refund_attempts SET updated_at=#{now} WHERE id=#{id} AND status IN ('PENDING','UNKNOWN')")
    int markChecked(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** 记录未决退款的渠道结果、退款单号和解决时间。 */
    @Update("""
            UPDATE refund_attempts SET status=#{next}, resolved_at=#{resolvedAt},
                provider_refund_no=#{providerRefundNo}
            WHERE id=#{id} AND status IN ('PENDING','UNKNOWN')
            """)
    int resolve(@Param("id") Long id, @Param("next") RefundAttemptStatus next,
                @Param("resolvedAt") LocalDateTime resolvedAt,
                @Param("providerRefundNo") String providerRefundNo);

    /** 将仍待定的退款标记为渠道结果未知。 */
    @Update("""
            UPDATE refund_attempts SET status='UNKNOWN' WHERE id=#{id} AND status='PENDING'
            """)
    int markUnknown(@Param("id") Long id);
}
