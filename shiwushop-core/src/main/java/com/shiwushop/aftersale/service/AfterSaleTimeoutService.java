package com.shiwushop.aftersale.service;

import com.shiwushop.aftersale.vo.timeout.AfterSaleTimeoutPageVO;
import com.shiwushop.aftersale.entity.timeout.AfterSaleTimeoutTask;
import com.shiwushop.aftersale.dto.timeout.CloseAfterSaleTimeoutDTO;

/** 登记售后阶段期限，并处理到期后生成的平台待办。 */
public interface AfterSaleTimeoutService {
    /** 只扫描到期队列，逐条在售后和关联行锁下复核，再激活或过期。 */
    void scan();

    /** 业务状态变更同事务登记下一期限并过期旧阶段，保留已关闭历史。 */
    void onStageChanged(Long caseId);

    /** 管理员读取已激活待办及处理记录。 */
    AfterSaleTimeoutTask detail(Long adminId, Long id);

    /** 先锁售后及关联行再锁待办，只有一名管理员可以领取。 */
    AfterSaleTimeoutTask claim(Long adminId, Long id);

    /** 经办人提交证据和结论后关闭；相同重复请求返回原记录。 */
    AfterSaleTimeoutTask close(Long adminId, Long id, CloseAfterSaleTimeoutDTO dto);

    /** 管理员按 ID 倒序读取已经激活的售后待办。 */
    AfterSaleTimeoutPageVO list(Long adminId, Long beforeId, int size);
}
