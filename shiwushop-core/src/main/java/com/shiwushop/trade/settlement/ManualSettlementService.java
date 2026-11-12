package com.shiwushop.trade.settlement;

import com.shiwushop.trade.settlement.dto.SettlementRequests;
import com.shiwushop.trade.settlement.vo.SettlementView;

/** 管理平台人工结算单及已登记付款后的调整与审核。 */
public interface ManualSettlementService {
    /** 由平台管理员游标查询指定店铺可纳入结算的订单。 */
    SettlementView.Candidates candidates(long adminId, long shopId, Long afterId, int size);

    /** 按店铺和游标查询管理员可见的结算单。 */
    SettlementView.Page adminList(long adminId, Long shopId, Long afterId, int size);

    /** 按收款人和游标查询商家本人的结算单。 */
    SettlementView.Page merchantList(long userId, Long afterId, int size);

    /** 读取平台结算详情，已登记付款时同步后续退款。 */
    SettlementView.Detail adminDetail(long adminId, long id);

    /** 按冻结的收款人身份读取商家结算详情。 */
    SettlementView.Detail merchantDetail(long userId, long id);

    /** 根据选定订单和请求键创建结算草稿。 */
    SettlementView.Detail create(long adminId, SettlementRequests.Create request);

    /** 复核结算草稿并登记审批结果。 */
    SettlementView.Detail approve(long adminId, long id, SettlementRequests.Key request);

    /** 将已审批结算单标记为付款处理中。 */
    SettlementView.Detail processing(long adminId, long id, SettlementRequests.Key request);

    /** 核对收款人和实付信息，登记平台已经线下完成的付款。 */
    SettlementView.Detail payment(long adminId, long id, SettlementRequests.Payment request);

    /** 按请求键作废结算单并保存作废原因和凭据。 */
    SettlementView.Detail voidSettlement(long adminId, long id, SettlementRequests.Void request);

    /** 为已登记付款的结算单追加更正。 */
    SettlementView.Detail correction(long adminId, long id, SettlementRequests.Correction request);

    /** 审核已登记付款结算单的指定调整项。 */
    SettlementView.Detail reviewAdjustment(long adminId, long id, long adjustmentId,
                                           SettlementRequests.Review request);
}
