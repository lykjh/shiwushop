package com.shiwushop.payment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;

import java.time.LocalDate;

/**
 * @param billDate 渠道账单对应的业务日期
 */
public record PaymentBillDownloadDTO(
    /** 支付渠道账单所属日期。 */
    @NotNull @Past LocalDate billDate
) {
}
