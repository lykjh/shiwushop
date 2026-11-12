package com.shiwushop.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.payment.entity.ReconciliationIssue;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

/** 查询、认领和关闭支付对账差异单。 */
public interface ReconciliationIssueMapper extends BaseMapper<ReconciliationIssue> {
    /** 按 ID 加锁读取对账差异单。 */
    @Select("SELECT * FROM payment_reconciliation_issues WHERE id=#{id} FOR UPDATE")
    ReconciliationIssue selectForUpdate(@Param("id") Long id);

    /** 按处理状态和 ID 游标查询差异单。 */
    @Select("<script>SELECT * FROM payment_reconciliation_issues WHERE 1=1 <if test='status != null'>AND status=#{status}</if> <if test='afterId != null'>AND id &lt; #{afterId}</if> ORDER BY id DESC LIMIT #{limit}</script>")
    List<ReconciliationIssue> selectSlice(@Param("status") String status, @Param("afterId") Long afterId,
                                          @Param("limit") int limit);

    /** 仅当差异仍开放且无人领取时登记经办人。 */
    @Update("UPDATE payment_reconciliation_issues SET claimed_by=#{actor} WHERE id=#{id} AND status='OPEN' AND claimed_by IS NULL")
    int claim(@Param("id") Long id, @Param("actor") Long actor);

    /** 记录差异结论、证据、人工处理引用及解决时间。 */
    @Update("UPDATE payment_reconciliation_issues SET status='RESOLVED', resolved_at=#{now}, resolved_evidence_id=#{evidenceId}, conclusion_type=#{type}, conclusion=#{conclusion}, manual_handling_reference=#{manual} WHERE id=#{id} AND status='OPEN' AND claimed_by=#{actor}")
    int resolve(@Param("id") Long id, @Param("actor") Long actor, @Param("now") LocalDateTime now,
                @Param("evidenceId") Long evidenceId, @Param("type") String type,
                @Param("conclusion") String conclusion, @Param("manual") String manual);
}
