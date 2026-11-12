package com.shiwushop.trade.settlement.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class SettlementRequests {
    private SettlementRequests() {
    }

    /**
     * @param orderId 订单 ID
     * @param ownershipEvidence 用于确认业务归属的证据
     */
    public record Selection(
        /** 关联订单 ID。 */
        @NotNull @Positive Long orderId,
        /** 本次结算收款归属的核对凭据。 */
        @NotBlank @Size(max = 255) String ownershipEvidence
    ) {
    }

    /**
     * @param shopId 店铺 ID
     * @param payeeUserId 结算款项的收款人用户 ID
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     * @param orders 本次申请纳入人工结算的订单明细，最多 50 项
     */
    public record Create(
        /** 所属店铺 ID。 */
        @NotNull @Positive Long shopId,
        /** 收款用户 ID。 */
        @NotNull @Positive Long payeeUserId,
        /** 请求幂等键，用于识别同一业务请求。 */
        @NotBlank @Pattern(regexp = "^[!-~]{1,64}$") String requestKey,
        /** 本次处理的订单列表。 */
        @NotEmpty @Size(max = 50) List<@Valid Selection> orders
    ) {
    }

    /**
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     */
    public record Key(
        /** 请求幂等键，用于识别同一业务请求。 */
        @NotBlank @Pattern(regexp = "^[!-~]{1,64}$") String requestKey
    ) {
    }

    /**
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     * @param actualAmount 本次已完成的人工结算实际付款金额
     * @param paidAt 实际支付发生的时间
     * @param method 人工结算实际付款使用的方式
     * @param externalReference 银行流水号等用于核对付款的外部编号
     * @param proofReference 能够核对实际付款的凭据引用
     * @param payeeUserId 本次已完成付款所对应的收款人用户 ID
     */
    public record Payment(
        /** 请求幂等键，用于识别同一业务请求。 */
        @NotBlank @Pattern(regexp = "^[!-~]{1,64}$") String requestKey,
        /** 本次登记的实际付款金额，单位元。 */
        @NotNull @DecimalMin("0.01") @Digits(integer = 16, fraction = 2) BigDecimal actualAmount,
        /** 支付或结算完成时间。 */
        @NotNull LocalDateTime paidAt,
        /** 实际付款方式。 */
        @NotBlank @Size(max = 32) String method,
        /** 外部付款流水或业务编号。 */
        @Size(max = 128) String externalReference,
        /** 实际付款凭据引用。 */
        @Size(max = 255) String proofReference,
        /** 收款用户 ID。 */
        @NotNull @Positive Long payeeUserId
    ) {
    }

    /**
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     * @param reason 人工结算此次处理或状态变化的原因
     * @param noPaymentEvidence 用于证明本结算单尚未实际付款的证据引用
     */
    public record Void(
        /** 请求幂等键，用于识别同一业务请求。 */
        @NotBlank @Pattern(regexp = "^[!-~]{1,64}$") String requestKey,
        /** 本次业务操作的原因。 */
        @NotBlank @Size(max = 500) String reason,
        /** 证明结算尚未实际付款的凭据。 */
        @NotBlank @Size(max = 255) String noPaymentEvidence
    ) {
    }

    /**
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     * @param kind 本次更正的目标类型，包括金额、收款人或付款凭据
     * @param amountDelta 本次更正或调整的金额变化量
     * @param proposedPayeeUserId 申请更正后的收款人用户 ID
     * @param replacementMethod 更正后的付款方式
     * @param replacementExternalReference 更正后的外部付款编号
     * @param replacementProofReference 更正后的付款凭据引用
     * @param reason 人工结算此次处理或状态变化的原因
     * @param evidenceReference 人工核对所用的凭据引用
     */
    public record Correction(
        /** 请求幂等键，用于识别同一业务请求。 */
        @NotBlank @Pattern(regexp = "^[!-~]{1,64}$") String requestKey,
        /** 更正类别：AMOUNT 金额、PAYEE 收款人、EVIDENCE 付款凭据。 */
        @NotBlank @Pattern(regexp = "AMOUNT|PAYEE|EVIDENCE") String kind,
        /** 更正申请的金额增减值，单位元。 */
        @Digits(integer = 16, fraction = 2) BigDecimal amountDelta,
        /** 更正申请中拟改为的收款用户 ID。 */
        @Positive Long proposedPayeeUserId,
        /** 更正后的付款方式。 */
        @Size(max = 32) String replacementMethod,
        /** 更正后的外部付款流水编号。 */
        @Size(max = 128) String replacementExternalReference,
        /** 更正后的付款凭据引用。 */
        @Size(max = 255) String replacementProofReference,
        /** 本次业务操作的原因。 */
        @NotBlank @Size(max = 500) String reason,
        /** 操作凭据引用。 */
        @NotBlank @Size(max = 255) String evidenceReference
    ) {
    }

    /**
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     * @param evidenceReference 人工核对所用的凭据引用
     */
    public record Review(
        /** 请求幂等键，用于识别同一业务请求。 */
        @NotBlank @Pattern(regexp = "^[!-~]{1,64}$") String requestKey,
        /** 操作凭据引用。 */
        @NotBlank @Size(max = 255) String evidenceReference
    ) {
    }
}
