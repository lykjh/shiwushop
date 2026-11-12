package com.shiwushop.trade.dto.shipment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * @param requestKey 区分本次操作并支持重试核对的幂等请求键
 * @param carrierName 运单上的承运商名称
 * @param trackingNo 承运商提供的物流单号
 * @param items 当前返回的明细列表
 */
public record ShipmentPackageCreateDTO(
    /** 请求幂等键，用于识别同一业务请求。 */
    @NotBlank @Size(max = 64) String requestKey,
    /** 物流承运商名称。 */
    @NotBlank @Size(max = 80) String carrierName,
    /** 物流运单号。 */
    @NotBlank @Size(max = 100) String trackingNo,
    /** 当前对象的明细列表。 */
    @NotEmpty List<@Valid Item> items
) {
    public ShipmentPackageCreateDTO {
        if (requestKey != null)
            requestKey = requestKey.strip();
        if (carrierName != null)
            carrierName = carrierName.strip();
        if (trackingNo != null)
            trackingNo = trackingNo.strip();
        if (items != null)
            items = List.copyOf(items);
    }

    /**
     * @param orderItemId 订单明细项 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     */
    public record Item(
        /** 关联订单明细 ID。 */
        @Positive Long orderItemId,
        /** 商品件数。 */
        @Positive int quantity
    ) {
    }
}
