package com.shiwushop.aftersale.dto.timeout;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param evidence 用于核对业务结果的证据
 * @param conclusion 审核或核对所得的文字结论
 */
public record CloseAfterSaleTimeoutDTO(
    /** 人工处理所依据的凭据。 */
    @NotBlank @Size(max = 1000) String evidence,
    /** 人工处理结论说明。 */
    @NotBlank @Size(max = 1000) String conclusion
) {
}
