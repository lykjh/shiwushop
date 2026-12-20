package com.shiwushop.unit.commerce.shipment;

import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.trade.shipment.ShipmentConfirmConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShipmentConfirmConsumerTest {
    final ShipmentService shipments = mock(ShipmentService.class);
    final ShipmentConfirmConsumer consumer = new ShipmentConfirmConsumer(shipments);

    @Test
    void deliveryAndRedeliveryUseBusinessIdempotence() {
        when(shipments.confirmDue(8L)).thenReturn(true);
        consumer.handle("shipment:8");
        consumer.handle("shipment:8");
        verify(shipments, times(2)).confirmDue(8L);
    }

    @Test
    void earlyDeliveryAndDatabaseFailureMustRetry() {
        when(shipments.confirmDue(8L)).thenReturn(false).thenThrow(new IllegalStateException("database failure"));
        assertThrows(IllegalStateException.class, () -> consumer.handle("shipment:8"));
        assertThrows(IllegalStateException.class, () -> consumer.handle("shipment:8"));
    }

    @Test
    void oldEventNumberCannotConfirmUnrelatedShipment() {
        consumer.handle("8");
        verifyNoInteractions(shipments);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "bad", "0", "-1", "shipment:0", "shipment:-1", "shipment:01",
            "shipment:9223372036854775808", "shipment: 8", "shipment:8\n"})
    void rejectsInvalidPayload(String payload) {
        assertThrows(IllegalArgumentException.class, () -> consumer.handle(payload));
        verifyNoInteractions(shipments);
    }
}
