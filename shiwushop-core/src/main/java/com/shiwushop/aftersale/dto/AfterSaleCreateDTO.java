package com.shiwushop.aftersale.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

/**
 * @param type 售后申请的类型代码
 * @param reason 售后申请此次处理或状态变化的原因
 * @param items 本次售后申请涉及的订单项及处理件数
 */
public record AfterSaleCreateDTO(
    /** 售后类型：REFUND_ONLY 仅退款、RETURN_REFUND 退货退款。 */
    @NotBlank @Pattern(regexp = "REFUND_ONLY|RETURN_REFUND") String type,
    /** 买家申请售后的原因。 */
    @NotBlank @Size(max = 500) String reason,
    /** 当前对象的明细列表。 */
    @NotEmpty @Size(max = 100) List<@NotNull @Valid Item> items
) {
    public AfterSaleCreateDTO {
        if (reason != null)
            reason = reason.strip();
    }

    /**
     * @param orderItemId 订单明细项 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param shipmentId 运单或包裹 ID
     * @param sourceKind 来源业务的类型
     */
    public record Item(
        /** 关联订单明细 ID。 */
        @NotNull @Positive Long orderItemId,
        /** 商品件数。 */
        @NotNull @Positive Integer quantity,
        /** 关联发货包裹 ID。 */
        @Positive Long shipmentId,
        /** 退款件数的履约来源：UNSHIPPED 未发货、SHIPMENT 指定包裹。 */
        @Pattern(regexp = "UNSHIPPED|SHIPMENT") String sourceKind
    ) {
        public Item(Long orderItemId, Integer quantity) {
            this(orderItemId, quantity, null, null);
        }

        public Item(Long orderItemId, Integer quantity, Long shipmentId) {
            this(orderItemId, quantity, shipmentId, null);
        }
    }
}
