package com.shiwushop.unit.product;

import com.shiwushop.common.BusinessException;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.product.entity.inventory.MarketingInventoryMovement;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.entity.product.Sku;
import com.shiwushop.product.mapper.product.InventoryMovementMapper;
import com.shiwushop.product.mapper.product.ProductMapper;
import com.shiwushop.product.mapper.product.SkuMapper;
import com.shiwushop.product.dto.inventory.InventoryMovementReason;
import com.shiwushop.product.mapper.product.InventoryMovementMapper.StockReturn;
import com.shiwushop.product.vo.stock.ReturnLine;
import com.shiwushop.product.vo.stock.ProductSale;
import com.shiwushop.product.service.impl.ProductStockServiceImpl;
import com.shiwushop.product.vo.stock.OrderDeduction;
import org.junit.jupiter.api.Test;

import java.util.List;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductStockServiceImplTests {
    final SkuMapper skus = mock(SkuMapper.class);
    final ProductMapper products = mock(ProductMapper.class);
    final InventoryMovementMapper movements = mock(InventoryMovementMapper.class);

    final MerchantShopAccess shops = mock(MerchantShopAccess.class);
    final ProductStockServiceImpl service = new ProductStockServiceImpl(skus, products, movements, shops);

    private void marketingSku(int stock, String status) {
        Sku sku = new Sku();
        sku.setId(7L);
        sku.setProductId(8L);
        sku.setStock(stock);
        sku.setStatus(status);
        Product product = new Product();
        product.setId(8L);
        product.setShopId(9L);
        when(skus.selectById(7L)).thenReturn(sku);
        when(skus.selectForUpdate(7L)).thenReturn(sku);
        when(products.selectById(8L)).thenReturn(product);
        when(skus.selectMarketingBinding(11L, 7L, 9L)).thenReturn(11L);
    }

    @Test
    void marketingAllocationWritesOneNormalMovementAndReturnsOriginalBalanceOnReplay() {
        marketingSku(5, "ACTIVE");
        when(skus.decreaseStock(7L, 2)).thenReturn(1);
        when(movements.insertMarketing(any())).thenAnswer(call -> {
            MarketingInventoryMovement row = call.getArgument(0);
            row.setId(31L);
            return 1;
        });
        var first = service.moveNormalForMarketing(4L, 7L, 11L, -2, "Req:1", "MARKETING_ALLOCATE");
        assertEquals(31L, first.movementId());
        assertEquals(3, first.normalBalanceAfter());
        assertFalse(first.replayed());
        ArgumentCaptor<MarketingInventoryMovement> saved = ArgumentCaptor.forClass(MarketingInventoryMovement.class);
        verify(movements).insertMarketing(saved.capture());
        assertEquals("MARKETING:Req:1", saved.getValue().getOperationKey());
        assertEquals(4L, saved.getValue().getActorUserId());
        when(movements.selectMarketingByKey("MARKETING:Req:1")).thenReturn(saved.getValue());
        var replay = service.moveNormalForMarketing(4L, 7L, 11L, -2, "Req:1", "MARKETING_ALLOCATE");
        assertEquals(31L, replay.movementId());
        assertEquals(3, replay.normalBalanceAfter());
        assertTrue(replay.replayed());
        verify(skus, times(1)).decreaseStock(7L, 2);
        assertEquals(409, assertThrows(BusinessException.class, () ->
                service.moveNormalForMarketing(4L, 7L, 11L, -1, "Req:1", "MARKETING_ALLOCATE")).getCode());
        assertEquals(409, assertThrows(BusinessException.class, () ->
                service.moveNormalForMarketing(5L, 7L, 11L, -2, "Req:1", "MARKETING_ALLOCATE")).getCode());
    }

    @Test
    void marketingReleaseRejectsInvalidDirectionAndNeverOverdrawsNormalStock() {
        marketingSku(0, "STOPPED");
        assertEquals(400, assertThrows(BusinessException.class, () ->
                service.moveNormalForMarketing(4L, 7L, 11L, 0, "K", "MARKETING_RELEASE")).getCode());
        assertEquals(400, assertThrows(BusinessException.class, () ->
                service.moveNormalForMarketing(4L, 7L, 11L, 1, "K", "MARKETING_ALLOCATE")).getCode());
        assertEquals(409, assertThrows(BusinessException.class, () ->
                service.moveNormalForMarketing(4L, 7L, 11L, -1, "K", "MARKETING_ALLOCATE")).getCode());
        verify(movements, never()).insertMarketing(any());
    }

    @Test
    void marketingReleaseReturnsAvailableStockAndKeepsOperationKeysCaseSensitive() {
        marketingSku(4, "STOPPED");
        when(skus.increaseStock(7L, 3)).thenReturn(1);
        when(movements.insertMarketing(any())).thenAnswer(call -> {
            MarketingInventoryMovement row = call.getArgument(0);
            row.setId(32L);
            return 1;
        });

        var result = service.moveNormalForMarketing(4L, 7L, 11L, 3, "Release:A", "MARKETING_RELEASE");

        assertEquals(7, result.normalBalanceAfter());
        assertEquals(3, result.normalDelta());
        assertFalse(result.replayed());
        verify(skus).increaseStock(7L, 3);
        ArgumentCaptor<MarketingInventoryMovement> saved = ArgumentCaptor.forClass(MarketingInventoryMovement.class);
        verify(movements).insertMarketing(saved.capture());
        assertEquals("MARKETING:Release:A", saved.getValue().getOperationKey());
    }

    @Test
    void concurrentKeyCollisionAcrossSkusIsAConflict() {
        marketingSku(5, "ACTIVE");
        when(skus.decreaseStock(7L, 1)).thenReturn(1);
        when(movements.insertMarketing(any())).thenThrow(new DuplicateKeyException("operation_key"));

        assertEquals(409, assertThrows(BusinessException.class, () ->
                service.moveNormalForMarketing(4L, 7L, 11L, -1, "shared-key", "MARKETING_ALLOCATE"))
                .getCode());
    }

    @Test
    void allocationAboveCartQuantityLimitUsesActualAvailableStock() {
        marketingSku(20_000, "ACTIVE");
        when(skus.decreaseStock(7L, 10_001)).thenReturn(1);
        when(movements.insertMarketing(any())).thenAnswer(call -> {
            MarketingInventoryMovement row = call.getArgument(0);
            row.setId(33L);
            return 1;
        });

        var result = service.moveNormalForMarketing(4L, 7L, 11L, -10_001,
                "larger-pool", "MARKETING_ALLOCATE");
        assertEquals(9_999, result.normalBalanceAfter());
        verify(skus).decreaseStock(7L, 10_001);
    }

    @Test
    void orderDeductionWritesTheMatchingLedgerEntry() {
        var lines = List.of(new OrderDeduction(7L, 9L, 2, 8), new OrderDeduction(8L, 10L, 3, 0));
        when(skus.deductForOrder(lines)).thenReturn(2);
        when(movements.insertOrderDeductions(5L, lines)).thenReturn(2);
        service.deductForOrder(5L, lines);
        var order = inOrder(skus, movements);
        order.verify(skus).deductForOrder(lines);
        order.verify(movements).insertOrderDeductions(5L, lines);
    }

    @Test
    void partialStockDeductionNeverWritesALedgerEntry() {
        var lines = List.of(new OrderDeduction(7L, 9L, 2, 8), new OrderDeduction(8L, 10L, 3, 0));
        when(skus.deductForOrder(lines)).thenReturn(1);
        assertEquals(409, assertThrows(BusinessException.class, () -> service.deductForOrder(5L, lines)).getCode());
        verifyNoInteractions(movements);
    }

    @Test
    void missingMovementAbortsCheckout() {
        var lines = List.of(new OrderDeduction(7L, 9L, 2, 8));
        when(skus.deductForOrder(lines)).thenReturn(1);
        assertEquals(409, assertThrows(BusinessException.class, () -> service.deductForOrder(5L, lines)).getCode());
    }

    @Test
    void cancellationAndRefundKeepTheirDifferentLedgerReasons() {
        var sku = new Sku();
        sku.setId(7L);
        sku.setStock(8);
        when(skus.selectForUpdateByIds(List.of(7L))).thenReturn(List.of(sku));
        when(skus.restoreStock(List.of(sku))).thenReturn(1);
        when(movements.insertReturns(any(), anyList())).thenReturn(1);

        var cancel = new ReturnLine(7L, 9L, 2, "ORDER_CANCEL_RETURN:5:9");
        var refund = new ReturnLine(7L, 9L, 2, "REFUND_SUCCESS:6:9");
        service.returnCancelledOrder(List.of(cancel));
        assertEquals(10, sku.getStock());
        service.returnRefund(List.of(refund));
        verify(movements).insertReturns(InventoryMovementReason.ORDER_CANCEL_RETURN,
                List.of(new StockReturn(cancel, 10)));
        verify(movements).insertReturns(InventoryMovementReason.REFUND_RETURN,
                List.of(new StockReturn(refund, 12)));
    }

    @Test
    void missingSkuOrOverflowCannotPartiallyRestoreStock() {
        var sku = new Sku();
        sku.setId(7L);
        sku.setStock(Integer.MAX_VALUE - 1);
        when(skus.selectForUpdateByIds(anyList())).thenReturn(List.of(sku));
        var first = new ReturnLine(7, 1, 1, "REFUND_SUCCESS:5:1");
        for (long id : List.of(8L, 7L)) {
            var second = new ReturnLine(id, 2, 1, "REFUND_SUCCESS:5:2");
            assertEquals(409, assertThrows(BusinessException.class,
                    () -> service.returnRefund(List.of(first, second))).getCode());
        }
        verify(skus, never()).restoreStock(anyList());
        verifyNoInteractions(movements);
    }

    @Test
    void saleUpdatesOnlyTheSoldCount() {
        service.recordSales(List.of(new ProductSale(8L, 3), new ProductSale(7L, 2), new ProductSale(8L, 4)));
        verify(products).increaseSoldCounts(List.of(new ProductSale(7, 2), new ProductSale(8, 7)));
        verifyNoInteractions(skus, movements);
    }
}
