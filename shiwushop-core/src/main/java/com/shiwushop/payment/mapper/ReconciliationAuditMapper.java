package com.shiwushop.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.payment.entity.ReconciliationAudit;
import org.apache.ibatis.annotations.*;

import java.util.List;

/** 保存平台处理支付对账差异时的操作审计。 */
public interface ReconciliationAuditMapper extends BaseMapper<ReconciliationAudit> {
    /** 按写入顺序列出指定差异单的处理审计。 */
    @Select("SELECT * FROM payment_reconciliation_issue_audit WHERE issue_id=#{issueId} ORDER BY id")
    List<ReconciliationAudit> selectForIssue(@Param("issueId") Long issueId);
}
