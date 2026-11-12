package com.shiwushop.merchant.service;

import com.shiwushop.merchant.dto.application.MerchantApplicationDecisionDTO;
import com.shiwushop.merchant.dto.application.MerchantApplicationSaveDTO;
import com.shiwushop.merchant.vo.application.MerchantApplicationVO;

import java.util.List;

/** 处理商家入驻资料、私有证照、审核和资质撤回。 */
public interface MerchantApplicationService {
    /** 创建一店一申请；资质图片须由申请人以私有用途上传。 */
    MerchantApplicationVO create(Long applicantId, MerchantApplicationSaveDTO request);
    /** 草稿原位修改；驳回后开启新版本，旧审核版本与证照引用保持不变。 */
    MerchantApplicationVO update(Long applicantId, Long id, MerchantApplicationSaveDTO request);
    /** 提交冻结当前证照版本；同一待审版本重复提交只返回原状态。 */
    MerchantApplicationVO submit(Long applicantId, Long id);
    /** 申请人撤回资质后即刻禁止新经营，原订单仍使用成交快照。 */
    MerchantApplicationVO withdraw(Long applicantId, Long id);
    /** 读取申请人自己名下的指定入驻申请。 */
    MerchantApplicationVO mine(Long applicantId, Long id);
    /** 审核在申请行锁下按版本只发生一次；批准时店铺、角色、审核行同事务提交。 */
    MerchantApplicationVO decide(Long reviewerId, Long id, MerchantApplicationDecisionDTO request);
    /** 列出当前已提交、等待管理员审核的入驻申请。 */
    List<MerchantApplicationVO> pending();
    /** 管理员读取前先确认媒体确实属于该申请的当前提交版本。 */
    Long reviewMediaId(Long applicationId, String documentType);
}
