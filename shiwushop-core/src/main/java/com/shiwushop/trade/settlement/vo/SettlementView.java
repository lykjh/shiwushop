package com.shiwushop.trade.settlement.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class SettlementView {
    private SettlementView() {
    }

    /**
     * @param orderId 订单 ID
     * @param shopId 店铺 ID
     * @param ownerUserIdAtOrder 下单时冻结的店铺店主用户 ID
     * @param eligibleAt 满足当前权益处理条件的最早时间
     * @param state 人工结算当前的状态
     * @param payableAmount 扣除适用优惠后应付的金额，单位为元
     * @param missingFacts 本次核算缺少业务事实的记录数
     */
    public record Candidate(
        /** 关联订单 ID。 */
        long orderId,
        /** 所属店铺 ID。 */
        long shopId,
        /** 下单时的店主用户 ID 快照。 */
        Long ownerUserIdAtOrder,
        /** 满足处理条件的最早时间。 */
        LocalDateTime eligibleAt,
        /** 结算资格：INELIGIBLE 不满足、REVIEW_REQUIRED 待核对、NO_PAYMENT 无须付款、PAYABLE 可结算。 */
        String state,
        /** 该订单当前可结算给收款人的金额，单位元。 */
        BigDecimal payableAmount,
        /** 尚未具备的结算事实或阻塞原因。 */
        List<String> missingFacts
    ) {
    }

    /**
     * @param items 当前返回的明细列表
     * @param nextAfterId 请求下一页时携带的 ID 游标
     */
    public record Candidates(
        /** 当前对象的明细列表。 */
        List<Candidate> items,
        /** 下一页的起始 ID 游标。 */
        Long nextAfterId
    ) {
    }

    /**
     * @param id 人工结算 ID
     * @param shopId 店铺 ID
     * @param payeeUserId 结算款项的收款人用户 ID
     * @param status 人工结算当前的状态
     * @param amount 本次操作涉及的金额，单位为元
     * @param paidAmount 原交易或订单实际支付的金额，单位为元
     * @param createdAt 记录的创建时间
     */
    public record Summary(
        /** 当前记录 ID。 */
        long id,
        /** 所属店铺 ID。 */
        long shopId,
        /** 收款用户 ID。 */
        long payeeUserId,
        /** 结算单状态：DRAFT 草稿、APPROVED 已审、PROCESSING 付款中、PAID 已付、VOID 作废。 */
        String status,
        /** 结算单核定应付金额，单位元。 */
        BigDecimal amount,
        /** 已支付金额，单位元。 */
        BigDecimal paidAmount,
        /** 记录创建时间。 */
        LocalDateTime createdAt
    ) {
    }

    /**
     * @param items 当前返回的明细列表
     * @param nextAfterId 请求下一页时携带的 ID 游标
     */
    public record Page(
        /** 当前对象的明细列表。 */
        List<Summary> items,
        /** 下一页的起始 ID 游标。 */
        Long nextAfterId
    ) {
    }

    /**
     * @param id 人工结算 ID
     * @param orderId 订单 ID
     * @param ownerUserIdAtOrder 下单时冻结的店铺店主用户 ID
     * @param ownershipEvidence 用于确认业务归属的证据
     * @param cashPaid 现金实际支付金额，单位为元
     * @param cashRefunded 现金退款金额，单位为元
     * @param platformSubsidy 由平台承担的补贴金额
     * @param platformReversal 已冲回的平台承担金额
     * @param costPlatform 平台承担的权益成本
     * @param costReversal 已冲回的权益成本
     * @param payableAmount 扣除适用优惠后应付的金额，单位为元
     */
    public record Line(
        /** 当前记录 ID。 */
        long id,
        /** 关联订单 ID。 */
        long orderId,
        /** 下单时的店主用户 ID 快照。 */
        Long ownerUserIdAtOrder,
        /** 本次结算收款归属的核对凭据。 */
        String ownershipEvidence,
        /** 订单现金实付金额，单位元。 */
        BigDecimal cashPaid,
        /** 已确认成功的现金退款金额，单位元。 */
        BigDecimal cashRefunded,
        /** 平台现金优惠承担金额，单位元。 */
        BigDecimal platformSubsidy,
        /** 已退回的平台现金优惠承担金额，单位元。 */
        BigDecimal platformReversal,
        /** 赠品或积分兑换成本中平台承担的金额，单位元。 */
        BigDecimal costPlatform,
        /** 已退回的平台成本承担金额，单位元。 */
        BigDecimal costReversal,
        /** 现金实付减退款并加平台净承担后的结算金额，单位元。 */
        BigDecimal payableAmount
    ) {
    }

    /**
     * @param id 人工结算 ID
     * @param lineId 明细行的 ID
     * @param sourceCaseId 触发本条记录的来源售后单 ID
     * @param kind 当前动作、记录或来源的类型
     * @param amountDelta 本次更正或调整的金额变化量
     * @param proposedPayeeUserId 申请更正后的收款人用户 ID
     * @param status 人工结算当前的状态
     * @param reason 人工结算此次处理或状态变化的原因
     * @param evidenceReference 人工核对所用的凭据引用
     * @param createdAt 记录的创建时间
     * @param reviewedAt 审核决定的提交时间
     * @param reviewEvidenceReference 审核时使用的证据引用
     * @param replacementMethod 更正后的付款方式
     * @param replacementExternalReference 更正后的外部付款编号
     * @param replacementProofReference 更正后的付款凭据引用
     */
    public record Adjustment(
        /** 当前记录 ID。 */
        long id,
        /** 结算单明细 ID。 */
        Long lineId,
        /** 触发调整的原售后单 ID。 */
        Long sourceCaseId,
        /** 调整类别：REFUND 退款、AMOUNT 金额、PAYEE 收款人、EVIDENCE 凭据。 */
        String kind,
        /** 更正申请的金额增减值，单位元。 */
        BigDecimal amountDelta,
        /** 更正申请中拟改为的收款用户 ID。 */
        Long proposedPayeeUserId,
        /** 调整单状态：OPEN 待复核、REVIEWED 已复核。 */
        String status,
        /** 本次业务操作的原因。 */
        String reason,
        /** 操作凭据引用。 */
        String evidenceReference,
        /** 记录创建时间。 */
        LocalDateTime createdAt,
        /** 审核完成时间。 */
        LocalDateTime reviewedAt,
        /** 人工核对结果凭据。 */
        String reviewEvidenceReference,
        /** 替换的付款方式，仅凭据更正时使用。 */
        String replacementMethod,
        /** 替换的外部流水，仅凭据更正时使用。 */
        String replacementExternalReference,
        /** 替换的付款凭据，仅凭据更正时使用。 */
        String replacementProofReference
    ) {
    }

    /**
     * @param id 人工结算 ID
     * @param actorUserId 执行该操作的用户 ID
     * @param action 执行的业务动作代码
     * @param summary 供列表展示或审计核对的摘要信息
     * @param occurredAt 业务事件实际发生的时间
     */
    public record Audit(
        /** 当前记录 ID。 */
        long id,
        /** 本次操作人用户 ID。 */
        Long actorUserId,
        /** 审计操作代码。 */
        String action,
        /** 审计或差异摘要。 */
        String summary,
        /** 审计事件发生时间。 */
        LocalDateTime occurredAt
    ) {
    }

    /**
     * @param id 人工结算 ID
     * @param shopId 店铺 ID
     * @param payeeUserId 结算款项的收款人用户 ID
     * @param status 人工结算当前的状态
     * @param amount 本次操作涉及的金额，单位为元
     * @param paidAmount 原交易或订单实际支付的金额，单位为元
     * @param paidAt 实际支付发生的时间
     * @param paymentMethod 实际完成付款所使用的方式
     * @param externalReference 站外付款或其他外部记录的编号
     * @param proofReference 证明付款或本次处理结果的凭据引用
     * @param createdAt 记录的创建时间
     * @param lines 订单、账单或结算对应的明细行
     * @param adjustments 结算单关联的调整记录
     * @param audit 关联的操作审计
     */
    public record Detail(
        /** 当前记录 ID。 */
        long id,
        /** 所属店铺 ID。 */
        long shopId,
        /** 收款用户 ID。 */
        long payeeUserId,
        /** 结算单状态：DRAFT 草稿、APPROVED 已审、PROCESSING 付款中、PAID 已付、VOID 作废。 */
        String status,
        /** 结算单核定应付金额，单位元。 */
        BigDecimal amount,
        /** 已支付金额，单位元。 */
        BigDecimal paidAmount,
        /** 支付或结算完成时间。 */
        LocalDateTime paidAt,
        /** 实际付款方式。 */
        String paymentMethod,
        /** 外部付款流水或业务编号。 */
        String externalReference,
        /** 实际付款凭据引用。 */
        String proofReference,
        /** 记录创建时间。 */
        LocalDateTime createdAt,
        /** 结算单明细列表。 */
        List<Line> lines,
        /** 结算单后续调整记录。 */
        List<Adjustment> adjustments,
        /** 审计事件列表。 */
        List<Audit> audit
    ) {
    }
}
