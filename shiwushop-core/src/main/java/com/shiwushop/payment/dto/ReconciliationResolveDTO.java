package com.shiwushop.payment.dto;

import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * @param evidenceId 关联的证据记录 ID
 * @param conclusionType 对账差异关闭时选择的结论类型
 * @param conclusion 审核或核对所得的文字结论
 * @param manualHandlingReference 平台人工处理对应的外部凭据或处理单号
 */
public record ReconciliationResolveDTO(
    /** 关联凭据记录 ID。 */
    @NotNull @Positive Long evidenceId,
    /** 人工处理结论类型。 */
    @NotBlank @Pattern(regexp = "CHANNEL_ONLY|LOCAL_ONLY|AMOUNT_MISMATCH|REFUND_STATUS_MISMATCH|NO_ACTION") String conclusionType,
    /** 人工处理结论说明。 */
    @NotBlank @CodePointLength(max = 1000) String conclusion,
    /** 线下人工处置凭据引用。 */
    @Pattern(regexp = ".+") @CodePointLength(max = 200) String manualHandlingReference
) {
    public ReconciliationResolveDTO {
        if (conclusionType != null)
            conclusionType = conclusionType.strip();
        if (conclusion != null)
            conclusion = conclusion.strip();
        if (manualHandlingReference != null)
            manualHandlingReference = manualHandlingReference.strip();
    }
}
