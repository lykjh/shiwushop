package com.shiwushop.unit.aftersale;

import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.aftersale.entity.AfterSaleItem;
import com.shiwushop.aftersale.mapper.AfterSaleCaseMapper;
import com.shiwushop.aftersale.mapper.AfterSaleItemMapper;
import com.shiwushop.aftersale.service.impl.AfterSaleLines;
import com.shiwushop.aftersale.service.impl.AfterSaleServiceImpl;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.trade.service.AfterSaleOrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ZeroCashAfterSaleCancellationTest {
    @Mock
    AfterSaleCaseMapper cases;
    @Mock
    AfterSaleOrderService orders;

    private final AfterSaleItemMapper items = mock(AfterSaleItemMapper.class);
    @Spy
    final AfterSaleLines lines = new AfterSaleLines(mock(AfterSaleOrderService.class), items, new ObjectMapper());
    @InjectMocks
    AfterSaleServiceImpl service;

    @Test
    void completedLegacyCancellationIsNotCreatedAgain() {
        Order order = new Order();
        order.setId(10L);
        var original = new OrderItem();
        original.setId(11L);
        original.setQuantity(2);
        var refunded = new AfterSaleItem();
        refunded.setOrderItemId(11L);
        refunded.setQuantity(2);
        when(items.reservations(10L)).thenReturn(List.of(refunded));

        service.cancelUnshippedZeroCash(order, List.of(original));

        verify(orders).shipment(10L);
        verify(items).reservations(10L);
        verify(cases, never()).insert(any(AfterSaleCase.class));
    }
}
