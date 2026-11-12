package com.shiwushop.aftersale.dto;

import jakarta.validation.constraints.NotNull;

/**
 * @param restockable 售后商品是否允许返还至库存
 */
public record ReturnReceiptDTO(
    /** 收到的退货是否允许回补库存。 */
    @NotNull Boolean restockable
) {
}
