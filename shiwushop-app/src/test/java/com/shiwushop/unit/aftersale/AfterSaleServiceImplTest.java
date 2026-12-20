package com.shiwushop.unit.aftersale;

import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.aftersale.entity.status.AfterSaleStatus;
import com.shiwushop.aftersale.mapper.AfterSaleAuditMapper;
import com.shiwushop.aftersale.mapper.AfterSaleCaseMapper;
import com.shiwushop.aftersale.service.impl.AfterSaleServiceImpl;
import com.shiwushop.aftersale.service.impl.AfterSaleAccess;
import com.shiwushop.common.BusinessException;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.service.AfterSaleOrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AfterSaleServiceImplTest {
    @Mock
    AfterSaleCaseMapper cases;
    @Mock
    AfterSaleAuditMapper audit;
    @Mock
    AfterSaleAccess access;
    @Mock
    PlatformTransactionManager transactions;
    @Mock
    Clock clock;
    @Mock
    AfterSaleOrderService orders;
    @Mock
    com.shiwushop.marketing.service.MarketingOrderSettlement promotions;
    @InjectMocks
    AfterSaleServiceImpl service;

    @Test
    void withdrawalLocksOrderBeforeCaseAndRejectsRefunding() {
        var sale = new AfterSaleCase();
        sale.setOrderId(5L);
        sale.setStatus(AfterSaleStatus.REFUNDING);
        var order = new Order();
        order.setUserId(7L);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(access.requireCase(9L)).thenReturn(sale);
        when(access.buyerOrder(7L, 5L)).thenReturn(order);
        when(cases.selectForUpdate(9L)).thenReturn(sale);
        BusinessException error = assertThrows(BusinessException.class, () -> service.withdraw(7L, 9L));
        assertEquals(409, error.getCode());
        var locks = inOrder(orders, cases);
        locks.verify(orders).lock(5L);
        locks.verify(cases).selectForUpdate(9L);
        verify(cases, never()).withdraw(any(), any(), any());
        verify(audit, never()).record(any(), any(), any(), any(), any());
    }
}
