package com.shiwushop.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.payment.entity.ReconciliationEvidence;
import org.apache.ibatis.annotations.*;

import java.util.List;

/** 保存支付对账差异关联的账单与核对证据。 */
public interface ReconciliationEvidenceMapper extends BaseMapper<ReconciliationEvidence> {
    /** 按写入顺序列出指定差异单的证据。 */
    @Select("SELECT * FROM payment_reconciliation_evidence WHERE issue_id=#{issueId} ORDER BY id")
    List<ReconciliationEvidence> selectForIssue(@Param("issueId") Long issueId);
}
