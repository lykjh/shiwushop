package com.shiwushop.integration.component.after_sale;

import com.shiwushop.aftersale.dto.AfterSaleCreateDTO;
import com.shiwushop.merchant.dto.shop.ShopReturnProfileSaveDTO;
import com.shiwushop.merchant.service.ShopReturnProfileService;
import com.shiwushop.aftersale.dto.AfterSaleReviewDTO;
import com.shiwushop.aftersale.dto.ReturnReceiptDTO;
import com.shiwushop.aftersale.dto.ReturnShipmentDTO;
import com.shiwushop.aftersale.vo.AfterSaleVO;
import com.shiwushop.common.BusinessException;
import com.shiwushop.payment.service.RefundGateway;
import com.shiwushop.trade.service.impl.LocalSimulationGateway;
import com.shiwushop.aftersale.mapper.refund.RefundAttemptMapper;
import com.shiwushop.aftersale.service.AfterSaleService;
import com.shiwushop.product.service.ReviewService;
import com.shiwushop.product.service.PublicReviewService;
import com.shiwushop.product.dto.review.ReviewCreateDTO;
import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.trade.dto.shipment.ShipmentCreateDTO;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = "shop.privacy.key-v1-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Transactional
class AfterSaleFlowTests {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private SqlSession sqlSession;
    @Autowired
    private ShopReturnProfileService returnProfiles;
    @Autowired
    private RefundAttemptMapper refundAttempts;
    @Autowired
    private AfterSaleService service;
    @Autowired
    private ShipmentService shipments;
    @Autowired
    private ReviewService reviews;
    @Autowired
    private PublicReviewService publicReviews;
    @MockitoBean(name = "localSimulationGateway")
    private LocalSimulationGateway gateway;

    @Test
    void completedRefundExcludesReviewOnlyAfterFullQuantityAndOnlyOnce() {
        Fixture fixture = fixture();
        Long productId = jdbc.queryForObject("SELECT product_id FROM skus WHERE id=?", Long.class, fixture.skuId());
        shipments.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(),
                new ShipmentCreateDTO("顺丰", "C03-REFUND"));
        shipments.confirmByBuyer(fixture.buyer(), fixture.orderId());
        reviews.create(fixture.buyer(), fixture.orderId(), fixture.itemId(),
                new ReviewCreateDTO(5, "退款前的真实评价", List.of()));
        assertEquals(1, publicReviews.summary(productId).reviewCount());

        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenAnswer(invocation -> new RefundGateway.Result(true,
                fixture.outTradeNo(), fixture.tradeNo(), null, new BigDecimal("10.00")));
        for (int n = 0; n < 2; n++) {
            AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                    new AfterSaleCreateDTO("REFUND_ONLY", "部分退款", List.of(
                            new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
            service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
            assertEquals("REFUNDED", service.refund(fixture.merchant(), fixture.shopId(), sale.id()).status());
            assertEquals(n == 0 ? 1 : 0, publicReviews.summary(productId).reviewCount());
            assertEquals("REFUNDED", service.refund(fixture.merchant(), fixture.shopId(), sale.id()).status());
            assertEquals(n == 0 ? 1 : 0, publicReviews.summary(productId).reviewCount());
        }
        assertEquals(0, jdbc.queryForObject("SELECT rating_sum FROM product_review_summaries WHERE product_id=?",
                Integer.class, productId));
    }

    @Test
    void partialRefundReservesQuantityAndReturnsUnshippedStockOnce() {
        Fixture fixture = fixture();
        String key = UUID.randomUUID().toString();
        AfterSaleCreateDTO request = new AfterSaleCreateDTO("REFUND_ONLY", "不需要了",
                List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1)));
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), key, request);
        assertEquals(sale.id(), service.create(fixture.buyer(), fixture.orderId(), key, request).id());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM after_sale_cases WHERE order_id=?",
                Integer.class, fixture.orderId()));
        assertEquals(409, assertThrows(BusinessException.class, () -> service.create(fixture.buyer(),
                fixture.orderId(), key, new AfterSaleCreateDTO("REFUND_ONLY", "变更理由",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))))).getCode());
        assertEquals(409, assertThrows(BusinessException.class, () -> service.create(fixture.buyer(),
                fixture.orderId(), UUID.randomUUID().toString(), new AfterSaleCreateDTO("REFUND_ONLY", "再退两件",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 2))))).getCode());
        assertEquals(404, assertThrows(BusinessException.class,
                () -> service.buyerDetail(fixture.merchant(), sale.id())).getCode());

        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(true,
                fixture.outTradeNo(), fixture.tradeNo(), null, new BigDecimal("10.00")));
        assertEquals("REFUNDED", service.refund(fixture.merchant(), fixture.shopId(), sale.id()).status());
        assertEquals("REFUNDED", service.refund(fixture.merchant(), fixture.shopId(), sale.id()).status());
        assertEquals(2, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE reason='REFUND_RETURN' " +
                "AND order_item_id=?", Integer.class, fixture.itemId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM refund_attempts WHERE case_id=?",
                Integer.class, sale.id()));
    }


    @Test
    void legacyRefundWithoutRequestKeyStillCompletesExactlyOnce() {
        Fixture fixture = fixture();
        var request = new AfterSaleCreateDTO("REFUND_ONLY", "退回一件",
                List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1)));
        var sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(), request);
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        jdbc.update("UPDATE after_sale_cases SET request_key=NULL WHERE id=?", sale.id());
        sqlSession.clearCache();
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(true,
                fixture.outTradeNo(), fixture.tradeNo(), null, new BigDecimal("10.00")));
        assertEquals("REFUNDED", service.refund(fixture.merchant(), fixture.shopId(), sale.id()).status());
        assertEquals("REFUNDED", service.refund(fixture.merchant(), fixture.shopId(), sale.id()).status());
        assertEquals(2, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM refund_attempts WHERE case_id=? AND status='SUCCESS'",
                Integer.class, sale.id()));
    }

    @Test
    void returnRequiresShipmentAndReceiptBeforeRefund() {
        Fixture fixture = fixture();
        AfterSaleCreateDTO request = new AfterSaleCreateDTO("RETURN_REFUND", "不合适",
                List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1)));
        assertEquals(409, assertThrows(BusinessException.class, () -> service.create(fixture.buyer(),
                fixture.orderId(), UUID.randomUUID().toString(), request)).getCode());
        shipments.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(),
                new ShipmentCreateDTO("顺丰", "SF-OUT"));
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(), request);
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        assertEquals(409, assertThrows(BusinessException.class,
                () -> service.refund(fixture.merchant(), fixture.shopId(), sale.id())).getCode());
        assertEquals("WAITING_RECEIPT", service.sendReturn(fixture.buyer(), sale.id(),
                new ReturnShipmentDTO("圆通", "YT-123")).status());
        assertEquals("WAITING_RECEIPT", service.sendReturn(fixture.buyer(), sale.id(),
                new ReturnShipmentDTO("圆通", "YT-123")).status());
        assertEquals(409, assertThrows(BusinessException.class,
                () -> service.sendReturn(fixture.buyer(), sale.id(),
                        new ReturnShipmentDTO("圆通", "OTHER"))).getCode());
        assertEquals("REFUNDING", service.receiveReturn(fixture.merchant(), fixture.shopId(), sale.id(),
                new ReturnReceiptDTO(true)).status());
        assertEquals(2, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
        assertEquals(409, assertThrows(BusinessException.class, () -> service.receiveReturn(
                fixture.merchant(), fixture.shopId(), sale.id(), new ReturnReceiptDTO(true))).getCode());
    }

    @Test
    void unsellableReturnDoesNotRefreshStockIndex() {
        Fixture fixture = fixture();
        shipments.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(),
                new ShipmentCreateDTO("顺丰", "SF-OUT"));
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("RETURN_REFUND", "商品损坏",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        service.sendReturn(fixture.buyer(), sale.id(), new ReturnShipmentDTO("圆通", "YT-123"));

        assertEquals("REFUNDING", service.receiveReturn(fixture.merchant(), fixture.shopId(), sale.id(),
                new ReturnReceiptDTO(false)).status());
        assertEquals(1, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(true,
                fixture.outTradeNo(), fixture.tradeNo(), null, new BigDecimal("10.00")));
        assertEquals("REFUNDED", service.refund(fixture.merchant(), fixture.shopId(), sale.id()).status());
        var detail = service.buyerDetail(fixture.buyer(), sale.id());
        assertEquals(detail, service.buyerList(fixture.buyer(), fixture.orderId(), null, 20).items().getFirst());
        assertEquals(detail, service.merchantList(fixture.merchant(), fixture.shopId(), null, "REFUNDED", 20)
                .items().getFirst());
        assertEquals(1, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
    }

    @Test
    void interruptedQueryLeavesUnknownAttemptForTheNextCheck() {
        Fixture fixture = fixture();
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "渠道查询暂不可用",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenThrow(new BusinessException(503, "渠道超时"));
        AfterSaleVO pending = service.refund(fixture.merchant(), fixture.shopId(), sale.id());
        String key = pending.refund().outRequestNo();
        jdbc.update("UPDATE refund_attempts SET requested_at=NOW()-INTERVAL 20 SECOND WHERE case_id=?", sale.id());
        sqlSession.clearCache();
        when(gateway.query(fixture.outTradeNo(), fixture.tradeNo(), key))
                .thenThrow(new BusinessException(503, "查询中断"))
                .thenReturn(new RefundGateway.Result(true, fixture.outTradeNo(), fixture.tradeNo(), key,
                        new BigDecimal("10.00")));
        AfterSaleVO retry = service.refund(fixture.merchant(), fixture.shopId(), sale.id());
        assertEquals(key, retry.refund().outRequestNo());
        assertEquals("UNKNOWN", retry.refund().status());
        verify(gateway).refund(fixture.outTradeNo(), fixture.tradeNo(), key, new BigDecimal("10.00"));
        assertEquals("REFUNDED", service.syncRefund(fixture.merchant(), fixture.shopId(), sale.id()).status());
        assertEquals(2, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
    }

    @Test
    void mismatchedRefundRequestNumberCannotSettleEvenWithTheRightAmount() {
        Fixture fixture = fixture();
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "核对原退款请求",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(true,
                fixture.outTradeNo(), fixture.tradeNo(), "DIFFERENT", new BigDecimal("10.00")));
        assertEquals(503, assertThrows(BusinessException.class,
                () -> service.refund(fixture.merchant(), fixture.shopId(), sale.id())).getCode());
        assertEquals("REFUNDING", service.buyerDetail(fixture.buyer(), sale.id()).status());
        assertEquals(1, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
    }

    @Test
    void unknownRefundKeepsOriginalRequestNumber() {
        Fixture fixture = fixture();
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "不需要了",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(false,
                fixture.outTradeNo(), fixture.tradeNo(), null, null));
        AfterSaleVO first = service.refund(fixture.merchant(), fixture.shopId(), sale.id());
        assertEquals("UNKNOWN", first.refund().status());
        AfterSaleVO second = service.refund(fixture.merchant(), fixture.shopId(), sale.id());
        assertEquals(first.refund().outRequestNo(), second.refund().outRequestNo());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM refund_attempts WHERE case_id=?",
                Integer.class, sale.id()));
    }

    @Test
    void queryConfirmsUnknownRefundAndDoesNotRefundTwice() {
        Fixture fixture = fixture();
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "退款查询",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(false,
                fixture.outTradeNo(), fixture.tradeNo(), null, null));
        AfterSaleVO first = service.refund(fixture.merchant(), fixture.shopId(), sale.id());
        jdbc.update("UPDATE refund_attempts SET requested_at=?, updated_at=? WHERE case_id=?",
                LocalDateTime.now().minusSeconds(20), LocalDateTime.now().minusSeconds(20), sale.id());
        when(gateway.query(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), eq(first.refund().outRequestNo())))
                .thenReturn(new RefundGateway.Result(true, fixture.outTradeNo(), fixture.tradeNo(),
                        first.refund().outRequestNo(), new BigDecimal("10.00")));
        service.reconcileUnknown();
        assertEquals("REFUNDED", service.buyerDetail(fixture.buyer(), sale.id()).status());
        assertEquals(2, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE reason='REFUND_RETURN' " +
                "AND order_item_id=?", Integer.class, fixture.itemId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM refund_attempts WHERE case_id=?",
                Integer.class, sale.id()));
    }

    @Test
    void reconciliationDoesNotSettleAfterItsLeaseIsReplaced() {
        Fixture fixture = fixture();
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "核对租约测试",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(false,
                fixture.outTradeNo(), fixture.tradeNo(), null, null));
        AfterSaleVO first = service.refund(fixture.merchant(), fixture.shopId(), sale.id());
        jdbc.update("UPDATE refund_attempts SET requested_at=?, updated_at=? WHERE case_id=?",
                LocalDateTime.now().minusSeconds(20), LocalDateTime.now().minusSeconds(20), sale.id());
        Long attemptId = jdbc.queryForObject("SELECT id FROM refund_attempts WHERE case_id=?",
                Long.class, sale.id());
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime lastCheck = jdbc.queryForObject("SELECT updated_at FROM refund_attempts WHERE id=?",
                LocalDateTime.class, attemptId);
        assertEquals(1, refundAttempts.claimReconciliation(attemptId, "first", now.minusSeconds(10), 120));
        assertEquals(lastCheck, jdbc.queryForObject("SELECT updated_at FROM refund_attempts WHERE id=?",
                LocalDateTime.class, attemptId));
        assertEquals(0, refundAttempts.claimReconciliation(attemptId, "second", now.minusSeconds(10), 120));
        jdbc.update("UPDATE refund_attempts SET reconcile_claim_until=DATE_SUB(NOW(3), INTERVAL 1 SECOND), " +
                "updated_at=updated_at WHERE id=?", attemptId);
        assertEquals(1, refundAttempts.claimReconciliation(attemptId, "second", now.minusSeconds(10), 120));
        refundAttempts.releaseReconciliation(attemptId, "second");
        assertEquals(lastCheck, jdbc.queryForObject("SELECT updated_at FROM refund_attempts WHERE id=?",
                LocalDateTime.class, attemptId));
        doAnswer(invocation -> {
            jdbc.update("UPDATE refund_attempts SET reconcile_claim_token=?, reconcile_claim_until=? WHERE case_id=?",
                    "new-owner", LocalDateTime.now().plusMinutes(2), sale.id());
            return new RefundGateway.Result(true, fixture.outTradeNo(), fixture.tradeNo(),
                    first.refund().outRequestNo(), new BigDecimal("10.00"));
        }).when(gateway).query(eq(fixture.outTradeNo()), eq(fixture.tradeNo()),
                eq(first.refund().outRequestNo()));

        service.reconcileUnknown();

        assertEquals("REFUNDING", service.buyerDetail(fixture.buyer(), sale.id()).status());
        assertEquals("UNKNOWN", jdbc.queryForObject("SELECT status FROM refund_attempts WHERE case_id=?",
                String.class, sale.id()));
        assertEquals("new-owner", jdbc.queryForObject(
                "SELECT reconcile_claim_token FROM refund_attempts WHERE case_id=?", String.class, sale.id()));
    }

    @Test
    void shippedItemsUseBoundedQueriesAndCanReplayInAnyOrder() {
        Fixture fixture = fixture();
        long order = fixture.orderId();
        jdbc.update("UPDATE orders SET total_amount=200,original_amount=200,pricing_version=1 WHERE id=?", order);
        jdbc.update("UPDATE payment_attempts SET amount=200 WHERE order_id=?", order);
        jdbc.update("UPDATE order_items SET original_unit_price=10,discount_amount=0,payable_amount=20 WHERE id=?",
                fixture.itemId());
        for (int i = 1; i < 10; i++)
            jdbc.update("""
                    INSERT INTO order_items (order_id,sku_id,product_name,sku_spec,quantity,unit_price,
                                             original_unit_price,discount_amount,payable_amount)
                    VALUES (?,?,?,'标准',2,10,10,0,20)
                    """, order, fixture.skuId(), "包裹商品" + i);
        shipments.ship(fixture.merchant(), fixture.shopId(), order, new ShipmentCreateDTO("顺丰", "REF-" + order));
        var lines = jdbc.query("SELECT id FROM order_items WHERE order_id=? ORDER BY id",
                (rs, row) -> new AfterSaleCreateDTO.Item(rs.getLong(1), 1), order);
        String key = UUID.randomUUID().toString();
        sqlSession.clearCache();
        int before = selectCount();
        var sale = service.create(fixture.buyer(), order, key, new AfterSaleCreateDTO("REFUND_ONLY", "部分退款", lines));
        int reads = selectCount() - before;
        assertEquals(10, sale.items().size());
        assertEquals(new BigDecimal("100.00"), sale.refundAmount());
        assertEquals(sale.id(), service.create(fixture.buyer(), order, key,
                new AfterSaleCreateDTO("REFUND_ONLY", "部分退款", lines.reversed())).id());
        var conflicting = new ArrayList<>(lines);
        conflicting.set(1, conflicting.getFirst());
        assertEquals(409, assertThrows(BusinessException.class, () -> service.create(fixture.buyer(), order, key,
                new AfterSaleCreateDTO("REFUND_ONLY", "部分退款", conflicting))).getCode());
        var next = service.create(fixture.buyer(), order, UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "剩余件数", lines.reversed()));
        assertEquals(new BigDecimal("100.00"), next.refundAmount());
        assertEquals(10, jdbc.queryForObject("""
                SELECT COUNT(*) FROM after_sale_items WHERE case_id=?
                  AND JSON_EXTRACT(unit_allocation,'$[0].from')=2
                  AND JSON_EXTRACT(unit_allocation,'$[0].to')=2
                """, Integer.class, next.id()));
        assertEquals(409, assertThrows(BusinessException.class, () -> service.create(fixture.buyer(), order,
                UUID.randomUUID().toString(), new AfterSaleCreateDTO("REFUND_ONLY", "已无可退件数", lines))).getCode());
        System.out.printf("SQL after-sale application 10 lines=%d%n", reads);
        assertTrue(reads > 0 && reads <= 24, "10 条商品明细的售后申请 SELECT 次数 " + reads);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "[]", "[null]", "{}", "[{\"from\":0,\"to\":0,\"cashMinor\":1000,\"pointUnits\":0}]",
            "[{\"from\":3,\"to\":3,\"cashMinor\":1000,\"pointUnits\":0}]",
            "[{\"from\":1,\"to\":2,\"cashMinor\":1000,\"pointUnits\":0}]",
            "[{\"from\":2,\"to\":1,\"cashMinor\":1000,\"pointUnits\":0}]"
    })
    void invalidReservationSnapshotCannotReuseAnAlreadyClaimedUnit(String snapshot) {
        Fixture f = fixture();
        jdbc.update("UPDATE orders SET original_amount=20,pricing_version=1 WHERE id=?", f.orderId());
        jdbc.update("UPDATE order_items SET original_unit_price=10,discount_amount=0,payable_amount=20 WHERE id=?",
                f.itemId());
        var request = new AfterSaleCreateDTO("REFUND_ONLY", "部分退款", List.of(new AfterSaleCreateDTO.Item(f.itemId(), 1)));
        var original = service.create(f.buyer(), f.orderId(), "first-reservation", request);
        jdbc.update("UPDATE after_sale_items SET unit_allocation=? WHERE case_id=?", snapshot, original.id());
        sqlSession.clearCache();
        assertEquals(409, assertThrows(BusinessException.class,
                () -> service.create(f.buyer(), f.orderId(), "another-reservation", request)).getCode());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM after_sale_cases WHERE order_id=?",
                Integer.class, f.orderId()));
    }

    @Test
    void twentyCasesUseBoundedQueriesAndKeepCursorOrder() {
        Fixture fixture = fixture();
        var expected = new ArrayList<AfterSaleVO>();
        for (int i = 0; i < 21; i++) {
            var sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                    new AfterSaleCreateDTO("REFUND_ONLY", "部分退款", List.of(
                            new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
            expected.addFirst(service.review(fixture.merchant(), fixture.shopId(), sale.id(),
                    new AfterSaleReviewDTO(false, "拒绝理由" + i)));
        }
        sqlSession.clearCache();
        int before = selectCount();
        var page = service.buyerList(fixture.buyer(), fixture.orderId(), null, 20);
        int reads = selectCount() - before;
        assertEquals(expected.subList(0, 20), page.items());
        assertEquals(expected.get(19).id(), page.nextBeforeId());
        assertEquals(List.of(expected.getLast()), service.buyerList(fixture.buyer(), fixture.orderId(),
                page.nextBeforeId(), 20).items());
        sqlSession.clearCache();
        before = selectCount();
        var merchant = service.merchantList(fixture.merchant(), fixture.shopId(), null, "REJECTED", 20);
        int merchantReads = selectCount() - before;
        assertEquals(page, merchant);
        // 会话计数含鉴权。主单和四类明细各读一次，次数与页内记录数无关。
        assertTrue(reads > 0 && reads <= 6, "买家 20 条售后 SELECT 次数 " + reads);
        assertTrue(merchantReads > 0 && merchantReads <= 7, "商家 20 条售后 SELECT 次数 " + merchantReads);
        sqlSession.clearCache();
        before = selectCount();
        var empty = service.buyerList(fixture.buyer(), fixture.orderId(), expected.getLast().id(), 20);
        int emptyReads = selectCount() - before;
        assertEquals(List.of(), empty.items());
        assertEquals(null, empty.nextBeforeId());
        System.out.printf("SQL after-sale page 20 cases buyer=%d merchant=%d empty=%d%n", reads, merchantReads, emptyReads);
        assertTrue(emptyReads > 0 && emptyReads <= 2, "空页 SELECT 次数 " + emptyReads);
    }

    private int selectCount() {
        return jdbc.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (rs, row) -> rs.getInt(2));
    }

    @Test
    void rejectionReleasesQuantityAndMerchantListUsesCursor() {
        Fixture fixture = fixture();
        AfterSaleCreateDTO request = new AfterSaleCreateDTO("REFUND_ONLY", "商品问题",
                List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 2)));
        AfterSaleVO first = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(), request);
        assertEquals(first.id(), service.merchantList(fixture.merchant(), fixture.shopId(), null,
                "REQUESTED", 1).items().getFirst().id());
        service.review(fixture.merchant(), fixture.shopId(), first.id(),
                new AfterSaleReviewDTO(false, "不符合条件"));
        AfterSaleVO second = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(), request);
        assertEquals(second.id(), service.buyerList(fixture.buyer(), fixture.orderId(), null, 1)
                .items().getFirst().id());
        assertEquals(first.id(), service.buyerList(fixture.buyer(), fixture.orderId(), second.id(), 1)
                .items().getFirst().id());
        assertEquals(null, service.buyerList(fixture.buyer(), fixture.orderId(), second.id(), 1)
                .nextBeforeId());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> service.merchantList(fixture.merchant(), fixture.shopId(), null, "WRONG", 10)).getCode());
    }

    @Test
    void shippingWaitsForAfterSaleAndStopsAfterFullRefund() {
        Fixture fixture = fixture();
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "整单退款",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 2))));
        assertEquals(409, assertThrows(BusinessException.class,
                () -> shipments.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(),
                        new ShipmentCreateDTO("顺丰", "SF-OUT"))).getCode());
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("20.00")))).thenReturn(new RefundGateway.Result(true,
                fixture.outTradeNo(), fixture.tradeNo(), null, new BigDecimal("20.00")));
        service.refund(fixture.merchant(), fixture.shopId(), sale.id());
        assertEquals(409, assertThrows(BusinessException.class,
                () -> shipments.ship(fixture.merchant(), fixture.shopId(), fixture.orderId(),
                        new ShipmentCreateDTO("顺丰", "SF-OUT"))).getCode());
    }

    @Test
    void mismatchedProviderAmountNeverSettlesRefund() {
        Fixture fixture = fixture();
        AfterSaleVO sale = service.create(fixture.buyer(), fixture.orderId(), UUID.randomUUID().toString(),
                new AfterSaleCreateDTO("REFUND_ONLY", "金额核对",
                        List.of(new AfterSaleCreateDTO.Item(fixture.itemId(), 1))));
        service.review(fixture.merchant(), fixture.shopId(), sale.id(), new AfterSaleReviewDTO(true, null));
        when(gateway.configured()).thenReturn(true);
        when(gateway.refund(eq(fixture.outTradeNo()), eq(fixture.tradeNo()), anyString(),
                eq(new BigDecimal("10.00")))).thenReturn(new RefundGateway.Result(true,
                fixture.outTradeNo(), fixture.tradeNo(), null, new BigDecimal("9.00")));
        assertEquals(503, assertThrows(BusinessException.class,
                () -> service.refund(fixture.merchant(), fixture.shopId(), sale.id())).getCode());
        assertEquals("PENDING", jdbc.queryForObject("SELECT status FROM refund_attempts WHERE case_id=?",
                String.class, sale.id()));
        assertEquals("REFUNDING", service.buyerDetail(fixture.buyer(), sale.id()).status());
        assertEquals(1, jdbc.queryForObject("SELECT stock FROM skus WHERE id=?", Integer.class, fixture.skuId()));
    }

    private Fixture fixture() {
        String token = UUID.randomUUID().toString().replace("-", "");
        Long buyer = user("buyer" + token, "USER");
        Long merchant = user("merchant" + token, "MERCHANT");
        jdbc.update("INSERT INTO shops (owner_user_id,name,enabled) VALUES (?,?,1)", merchant, "售后店铺" + token);
        Long shopId = jdbc.queryForObject("SELECT id FROM shops WHERE name=?", Long.class, "售后店铺" + token);
        ShopReturnProfileSaveDTO destination = new ShopReturnProfileSaveDTO();
        destination.setContactName("王明");
        destination.setContactPhone("13912345678");
        destination.setConsignee("张明");
        destination.setPhone("13812345678");
        destination.setProvince("江苏省");
        destination.setCity("南京市");
        destination.setDistrict("鼓楼区");
        destination.setDetail("中山北路28号");
        returnProfiles.save(shopId, merchant, destination);
        jdbc.update("INSERT INTO categories (name,level,visible,sort_order) VALUES (?,1,1,0)", "售后分类" + token);
        Long categoryId = jdbc.queryForObject("SELECT id FROM categories WHERE name=?", Long.class, "售后分类" + token);
        jdbc.update("INSERT INTO products (shop_id,category_id,name,status) VALUES (?,?,?,'ON_SALE')",
                shopId, categoryId, "售后商品" + token);
        Long productId = jdbc.queryForObject("SELECT id FROM products WHERE name=?", Long.class, "售后商品" + token);
        jdbc.update("INSERT INTO skus (product_id,option_signature,price,stock) VALUES (?,?,10,1)",
                productId, token + token);
        Long skuId = jdbc.queryForObject("SELECT id FROM skus WHERE product_id=?", Long.class, productId);
        jdbc.update("INSERT INTO orders (user_id,shop_id,total_amount,status,pay_expires_at,paid_at," +
                        "consignee_ciphertext,phone_ciphertext,province,city,district,detail_ciphertext,shipping_key_version) " +
                        "VALUES (?, ?, 20, 'PAID', NOW(), NOW(), ?, ?, '北京', '北京', '海淀', ?, 1)",
                buyer, shopId, new byte[]{1}, new byte[]{1}, new byte[]{1});
        Long orderId = jdbc.queryForObject("SELECT id FROM orders WHERE user_id=? AND shop_id=?", Long.class, buyer,
                shopId);
        jdbc.update("INSERT INTO order_items (order_id,sku_id,product_name,sku_spec,quantity,unit_price) " +
                "VALUES (?,?,?,'标准',2,10)", orderId, skuId, "售后商品" + token);
        Long itemId = jdbc.queryForObject("SELECT id FROM order_items WHERE order_id=?", Long.class, orderId);
        String outTradeNo = "SHIWUSHOP" + token;
        String tradeNo = "TRADE" + token;
        jdbc.update("INSERT INTO payment_attempts (order_id,channel,out_trade_no,alipay_trade_no,app_id,seller_id," +
                        "amount,status,paid_at) VALUES (?,'ALIPAY_SANDBOX',?,?,'app','seller',20,'SUCCESS',NOW())",
                orderId, outTradeNo, tradeNo);
        return new Fixture(buyer, merchant, shopId, orderId, itemId, skuId, outTradeNo, tradeNo);
    }

    private Long user(String name, String role) {
        jdbc.update("INSERT INTO users (nickname) VALUES (?)", name);
        Long id = jdbc.queryForObject("SELECT id FROM users WHERE nickname=?", Long.class, name);
        jdbc.update("INSERT INTO user_accounts (user_id,username,password_hash,role,status) VALUES (?,?,?,?,'ACTIVE')",
                id, name, "test-only", role);
        return id;
    }

    private record Fixture(Long buyer, Long merchant, Long shopId, Long orderId, Long itemId, Long skuId,
                           String outTradeNo, String tradeNo) {
    }
}
