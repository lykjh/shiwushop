package com.shiwushop.trade.shipment;

import java.time.LocalDateTime;

public record ShipmentSignedEvent(Long shipmentId, LocalDateTime deadline) {
}
