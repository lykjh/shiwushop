package com.shiwushop.unit.settlement;

import com.shiwushop.trade.settlement.AfterSaleSettlementFacts;
import com.shiwushop.marketing.service.MarketingOrderSettlement;
import com.shiwushop.marketing.service.MarketingSettlementFacts;
import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.merchant.service.ShopService;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.settlement.dto.SettlementRequests;
import com.shiwushop.trade.settlement.impl.ManualSettlementServiceImpl;
import com.shiwushop.trade.settlement.impl.SettlementSources;
import com.shiwushop.trade.settlement.mapper.ManualSettlementMapper;
import com.shiwushop.trade.vo.order.OrderFulfillmentVO;
import com.shiwushop.user.service.AccountAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ManualSettlementServiceTest {
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-11-07T00:00:00Z"), ZoneOffset.UTC);
    private final ManualSettlementMapper settlements = mock(ManualSettlementMapper.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final ShopService shops = mock(ShopService.class);
    private final MarketingSettlementFacts marketing = mock(MarketingSettlementFacts.class);
    private final AfterSaleSettlementFacts afterSales = mock(AfterSaleSettlementFacts.class);
    private OrderFulfillmentVO progress;
    private final ManualSettlementServiceImpl service = new ManualSettlementServiceImpl(settlements,
            new SettlementSources(settlements, orders, mock(MarketingOrderSettlement.class), marketing,
                    afterSales, NOW), shops, mock(AccountAccess.class), NOW);

    private static OrderMapper.ProgressRow progressRow(OrderFulfillmentVO progress) {
        var row = new OrderMapper.ProgressRow();
        row.setOrderId(11L);
        row.setProgress(progress);
        return row;
    }

    @BeforeEach
    void setup() {
        when(shops.findById(7L)).thenReturn(mock(Shop.class));
        when(afterSales.casesByOrder(List.of(11L))).thenReturn(Map.of(11L, List.of()));
        when(settlements.itemFacts(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.ItemFacts(
                1, 0, 0, 0, money("80"))));
        progress = new OrderFulfillmentVO();
        progress.setTotalQuantity(1);
        progress.setShippedQuantity(1);
        progress.setConfirmedQuantity(1);
        when(orders.fulfillmentByOrder(List.of(11L))).thenReturn(Map.of(11L, progressRow(progress)));
    }

    @Test
    void sevenFullDaysAndFrozenPlatformShareDetermineCashPayable() {
        Order order = order("CASH", "80.00", "100.00", "20.00", "12.00");
        when(orders.settlementCandidates(7, null, 21)).thenReturn(List.of(order));
        when(settlements.itemFacts(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.ItemFacts(1, 0, 0, 0, money("80"))));
        when(settlements.successfulPayments(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.PaymentFact(31, money("80"))));
        when(marketing.snapshots(List.of(11L))).thenReturn(Map.of(11L, new MarketingSettlementFacts.Snapshot(
                new MarketingSettlementFacts.Totals(money("20"), money("12"), money("8"),
                        money("0"), 0, 0, 0, 0), List.of())));

        order.setFullyReceivedAt(LocalDateTime.of(2026, 10, 31, 0, 0, 1));
        var early = service.candidates(1, 7, null, 20).items().getFirst();
        assertEquals("INELIGIBLE", early.state());
        assertNull(early.payableAmount());

        order.setFullyReceivedAt(LocalDateTime.of(2026, 10, 31, 0, 0));
        var payable = service.candidates(1, 7, null, 20).items().getFirst();
        assertEquals("PAYABLE", payable.state());
        assertEquals(money("92"), payable.payableAmount());

        var partial = new OrderFulfillmentVO();
        partial.setTotalQuantity(2);
        partial.setShippedQuantity(1);
        partial.setConfirmedQuantity(1);
        when(orders.fulfillmentByOrder(List.of(11L))).thenReturn(Map.of(11L, progressRow(partial)));
        assertEquals("INELIGIBLE", service.candidates(1, 7, null, 20).items().getFirst().state());
        when(orders.fulfillmentByOrder(List.of(11L))).thenReturn(Map.of(11L, progressRow(progress)));

        when(afterSales.casesByOrder(List.of(11L))).thenReturn(Map.of(11L, List.of(new AfterSaleSettlementFacts.Case(
                41, "REFUNDED", money("20"), money("20"), 0, 1))));
        when(marketing.snapshots(List.of(11L))).thenReturn(Map.of(11L, new MarketingSettlementFacts.Snapshot(
                new MarketingSettlementFacts.Totals(money("20"), money("12"), money("8"),
                        money("0"), 0, 0, 0, 0),
                List.of(new MarketingSettlementFacts.Reversal(41, money("20"), money("3"),
                        money("0"), 1, 1, 0)))));
        assertEquals(money("69"), service.candidates(1, 7, null, 20).items().getFirst().payableAmount());
    }

    @Test
    void draftKeepsTheV42SourceHashIncludingRefundsAndFrozenShares() {
        Order order = order("CASH", "80", "100", "20", "12");
        when(shops.lockById(7L)).thenReturn(mock(Shop.class));
        when(orders.selectForUpdate(11L)).thenReturn(order);
        when(settlements.successfulPayments(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.PaymentFact(31, money("80"))));
        when(afterSales.casesByOrder(List.of(11L))).thenReturn(Map.of(11L, List.of(
                new AfterSaleSettlementFacts.Case(40, "REJECTED", money("2"), money("0"), 0, 1),
                new AfterSaleSettlementFacts.Case(41, "REFUNDED", money("20"), money("20"), 0, 1))));
        when(marketing.snapshots(List.of(11L))).thenReturn(Map.of(11L, new MarketingSettlementFacts.Snapshot(
                new MarketingSettlementFacts.Totals(money("20"), money("12"), money("8"),
                        money("0"), 0, 0, 0, 0),
                List.of(new MarketingSettlementFacts.Reversal(41, money("20"), money("3"),
                        money("0"), 1, 1, 0)))));
        var head = mock(ManualSettlementMapper.Head.class);
        when(settlements.reserveRequest(eq(7L), eq(9L), eq(1L), eq("settle"), any())).thenAnswer(call -> {
            byte[] requestHash = call.getArgument(4);
            when(head.requestHash()).thenReturn(requestHash);
            return 51L;
        });
        when(settlements.head(51L, true)).thenReturn(head);
        when(settlements.head(51L, false)).thenReturn(head);

        service.create(1, new SettlementRequests.Create(7L, 9L, "settle",
                List.of(new SettlementRequests.Selection(11L, "owner"))));

        var hash = ArgumentCaptor.forClass(byte[].class);
        verify(settlements).addLine(eq(51L), eq(11L), eq(9L), eq("owner"),
                eq(money("80")), eq(money("20")), eq(money("12")), eq(money("3")),
                eq(money("0")), eq(money("0")), eq(money("69")), hash.capture(), eq("[41]"));
        String legacy = "67c02e978dfa694ea6805032de238f682da2b507f2e649bb37d99508bf4a5c63";
        assertEquals(legacy, HexFormat.of().formatHex(hash.getValue()));

        // 旧草稿的审核和付款处理只看业务字段，不能受新版展示字符串影响。
        when(head.id()).thenReturn(51L);
        when(head.status()).thenReturn("DRAFT");
        when(head.shopId()).thenReturn(7L);
        when(head.payeeUserId()).thenReturn(9L);
        when(head.amount()).thenReturn(money("69"));
        when(settlements.lines(51L)).thenReturn(List.of(new ManualSettlementMapper.Line(
                101, 51, 11, 9L, "owner", money("80"), money("20"), money("12"), money("3"),
                money("0"), money("0"), money("69"), HexFormat.of().parseHex(legacy))));
        var renamed = new OrderFulfillmentVO() {
            @Override public String toString() { return "履约进度展示已调整"; }
        };
        renamed.setTotalQuantity(1);
        renamed.setShippedQuantity(1);
        renamed.setConfirmedQuantity(1);
        when(orders.fulfillmentByOrder(List.of(11L))).thenReturn(Map.of(11L, progressRow(renamed)));
        when(settlements.approve(eq(51L), eq(1L), eq("approve"), any())).thenReturn(1);
        when(settlements.processing(eq(51L), eq(1L), eq("process"), any())).thenReturn(1);
        service.approve(1, 51, new SettlementRequests.Key("approve"));
        when(head.status()).thenReturn("APPROVED");
        service.processing(1, 51, new SettlementRequests.Key("process"));
    }

    @Test
    void zeroCashNeedsPlatformSubsidyAndPointsNeedFrozenCost() {
        Order order = order("ZERO_CASH", "0", "10", "10", "10");
        when(orders.settlementCandidates(7, null, 21)).thenReturn(List.of(order));
        when(settlements.itemFacts(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.ItemFacts(1, 0, 0, 0, money("0"))));
        when(marketing.snapshots(List.of(11L))).thenReturn(Map.of(11L, new MarketingSettlementFacts.Snapshot(
                new MarketingSettlementFacts.Totals(money("10"), money("10"), money("0"),
                        money("0"), 0, 0, 0, 0), List.of())));
        assertEquals(money("10"), service.candidates(1, 7, null, 20).items().getFirst().payableAmount());

        order.setSettlementKind("POINTS");
        order.setBusinessType("POINTS");
        order.setOriginalAmount(money("0"));
        order.setDiscountAmount(money("0"));
        order.setPlatformSubsidyAmount(money("0"));
        when(settlements.itemFacts(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.ItemFacts(1, 0, 1, 0, money("0"))));
        when(marketing.snapshots(List.of(11L))).thenReturn(Map.of(11L, new MarketingSettlementFacts.Snapshot(
                new MarketingSettlementFacts.Totals(money("0"), money("0"), money("0"),
                        money("0"), 0, 0, 0, 0), List.of())));
        var missing = service.candidates(1, 7, null, 20).items().getFirst();
        assertEquals("REVIEW_REQUIRED", missing.state());
        assertEquals(List.of("FROZEN_SUPPLY_COST_MISSING"), missing.missingFacts());
    }

    @Test
    void pendingAfterSaleAndUnresolvedRefundNeverBecomePayable() {
        when(orders.settlementCandidates(7, null, 21)).thenReturn(List.of(order("CASH", "80", "100", "20", "12")));
        when(afterSales.casesByOrder(List.of(11L))).thenReturn(Map.of(11L, List.of(new AfterSaleSettlementFacts.Case(
                41, "REFUNDING", money("20"), money("0"), 1, 1))));
        var candidate = service.candidates(1, 7, null, 20).items().getFirst();
        assertEquals("INELIGIBLE", candidate.state());
        assertEquals(List.of("REFUND_RESULT_UNRESOLVED", "AFTER_SALE_IN_PROGRESS"), candidate.missingFacts());
    }

    @Test
    void fullyRefundedOrderNeedsNoPaymentAndExcessRefundRequiresReview() {
        when(orders.settlementCandidates(7, null, 21)).thenReturn(List.of(order("CASH", "10", "10", "0", "0")));
        when(settlements.successfulPayments(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.PaymentFact(31, money("10"))));
        when(settlements.itemFacts(List.of(11L))).thenReturn(Map.of(11L, new ManualSettlementMapper.ItemFacts(1, 0, 0, 0, money("10"))));
        when(marketing.snapshots(List.of(11L))).thenReturn(Map.of(11L, new MarketingSettlementFacts.Snapshot(
                new MarketingSettlementFacts.Totals(money("0"), money("0"), money("0"),
                        money("0"), 0, 0, 0, 0), List.of(new MarketingSettlementFacts.Reversal(
                        41, money("10"), money("0"), money("0"), 1, 1, 0)))));
        when(afterSales.casesByOrder(List.of(11L))).thenReturn(Map.of(11L, List.of(new AfterSaleSettlementFacts.Case(
                41, "REFUNDED", money("10"), money("10"), 0, 1))));
        assertEquals("NO_PAYMENT", service.candidates(1, 7, null, 20).items().getFirst().state());
        when(afterSales.casesByOrder(List.of(11L))).thenReturn(Map.of(11L, List.of(new AfterSaleSettlementFacts.Case(
                41, "REFUNDED", money("11"), money("11"), 0, 1))));
        assertEquals("REVIEW_REQUIRED", service.candidates(1, 7, null, 20).items().getFirst().state());
    }

    private static Order order(String kind, String total, String original, String discount, String subsidy) {
        var order = new Order();
        order.setId(11L);
        order.setShopId(7L);
        order.setShopOwnerUserIdAtOrder(9L);
        order.setStatus(OrderStatus.PAID);
        order.setSettlementKind(kind);
        order.setBusinessType("NORMAL");
        order.setTotalAmount(money(total));
        order.setOriginalAmount(money(original));
        order.setDiscountAmount(money(discount));
        order.setPlatformSubsidyAmount(money(subsidy));
        order.setPricingVersion(1);
        order.setFullyReceivedAt(LocalDateTime.of(2026, 10, 31, 0, 0));
        return order;
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount).setScale(2);
    }
}
