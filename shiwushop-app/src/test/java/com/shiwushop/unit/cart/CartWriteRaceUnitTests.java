package com.shiwushop.unit.cart;

import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.common.BusinessException;
import com.shiwushop.trade.entity.cart.CartItem;
import com.shiwushop.trade.mapper.cart.CartItemMapper;
import com.shiwushop.product.entity.product.Sku;
import com.shiwushop.product.service.TradingProductService;
import com.shiwushop.trade.service.impl.CartServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CartWriteRaceUnitTests {
    @Mock
    CartItemMapper items;
    @Mock
    TradingProductService products;
    @Mock
    AccountAccess accounts;
    @InjectMocks
    CartServiceImpl service;

    @Test
    void updateRejectsItemDeletedAfterOwnershipRead() {
        CartItem item = new CartItem();
        item.setId(11L);
        item.setUserId(7L);
        item.setSkuId(19L);
        item.setQuantity(1);
        Sku sku = new Sku();
        sku.setStock(10);
        when(items.selectOne(any())).thenReturn(item);
        when(products.findSku(19L)).thenReturn(sku);
        when(items.updateById(item)).thenReturn(0);

        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.updateQuantity(7L, 11L, 2)).getCode());
        verify(items).updateById(item);
    }

    @Test
    void deleteRejectsItemDeletedAfterOwnershipRead() {
        CartItem item = new CartItem();
        item.setId(11L);
        item.setUserId(7L);
        when(items.selectOne(any())).thenReturn(item);
        when(items.deleteById(11L)).thenReturn(0);

        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.delete(7L, 11L)).getCode());
        verify(items).deleteById(11L);
    }
}
