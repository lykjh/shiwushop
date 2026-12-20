package com.shiwushop.trade.entity.shipment;

import com.shiwushop.trade.entity.status.ShipmentStatus;

import java.time.LocalDateTime;

/** 一条实际分包记录及其履约状态。 */
public record ShipmentAllocation(Long shipmentId, Long orderItemId, int quantity, String allocationState,
                                 ShipmentStatus status, LocalDateTime confirmedAt) {
}
