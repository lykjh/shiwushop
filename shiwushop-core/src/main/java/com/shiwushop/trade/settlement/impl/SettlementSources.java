package com.shiwushop.trade.settlement.impl;

import com.shiwushop.marketing.service.MarketingOrderSettlement;
import com.shiwushop.marketing.service.MarketingSettlementFacts;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.settlement.AfterSaleSettlementFacts;
import com.shiwushop.trade.settlement.impl.SettlementCalculation.Quote;
import com.shiwushop.trade.settlement.mapper.ManualSettlementMapper;
import com.shiwushop.trade.settlement.mapper.ManualSettlementMapper.AccountedRefund;
import com.shiwushop.trade.settlement.vo.SettlementView;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 结算列表使用同一读快照。建单、复核和退款核对先按订单号升序锁定营销来源和订单。 */
@Component
@RequiredArgsConstructor
public class SettlementSources {
    private final ManualSettlementMapper settlements;
    private final OrderMapper orders;
    private final MarketingOrderSettlement sourceLocks;
    private final MarketingSettlementFacts marketing;
    private final AfterSaleSettlementFacts afterSales;
    private final Clock businessClock;

    SettlementView.Candidates candidates(long shopId, Long afterId, int limit) {
        var rows = orders.settlementCandidates(shopId, afterId, limit + 1);
        boolean more = rows.size() > limit;
        var page = more ? rows.subList(0, limit) : rows;
        var quotes = quotes(page, Map.of());
        var results = page.stream().map(o -> quotes.get(o.getId()).candidate()).toList();
        return new SettlementView.Candidates(results, more ? page.getLast().getId() : null);
    }

    Order lockOrder(long orderId) {
        sourceLocks.lockSource(orderId);
        return orders.selectForUpdate(orderId);
    }

    /** 上一步已判为不可结算的订单，不再读取下一步的明细。 */
    Map<Long, Quote> quotes(List<Order> batch, Map<Long, String> evidence) {
        var now = LocalDateTime.now(businessClock);
        Map<Long, Quote> results = new HashMap<>();
        var due = eligible(batch, results, order -> SettlementCalculation.ineligible(order, now));
        if (due.isEmpty())
            return results;

        var progress = orders.fulfillmentByOrder(due.stream().map(Order::getId).toList());
        var received = eligible(due, results, order -> {
            var row = progress.get(order.getId());
            if (row != null && SettlementCalculation.received(row.getProgress()))
                return null;
            return SettlementCalculation.blocked(order, List.of("FULL_RECEIPT_PROGRESS_INCOMPLETE"));
        });
        if (received.isEmpty())
            return results;

        var ids = received.stream().map(Order::getId).toList();
        var items = settlements.itemFacts(ids);
        var cases = afterSales.casesByOrder(ids);
        var ready = eligible(received, results, order -> {
            long id = order.getId();
            return SettlementCalculation.checkAfterSales(order, evidence.get(id), items.get(id),
                    cases.getOrDefault(id, List.of()));
        });
        if (ready.isEmpty())
            return results;

        var payableIds = ready.stream().map(Order::getId).toList();
        var promotions = marketing.snapshots(payableIds);
        var payments = settlements.successfulPayments(payableIds);
        for (Order order : ready) {
            long id = order.getId();
            var promotion = promotions.get(id);
            var facts = new SettlementCalculation(order, progress.get(id).getProgress(), items.get(id),
                    cases.getOrDefault(id, List.of()), promotion.totals(), SettlementCalculation.byCase(promotion),
                    payments.get(id));
            results.put(id, facts.quote(evidence.get(id)));
        }
        return results;
    }

    private static List<Order> eligible(List<Order> batch, Map<Long, Quote> results,
                                        Function<Order, Quote> disqualification) {
        List<Order> accepted = new ArrayList<>();
        for (Order order : batch) {
            var blocked = disqualification.apply(order);
            if (blocked == null)
                accepted.add(order);
            else
                results.put(order.getId(), blocked);
        }
        return accepted;
    }

    record Refund(long lineId, AfterSaleSettlementFacts.Case sale, MarketingSettlementFacts.Reversal share) {}

    List<Refund> pendingRefunds(long settlementId) {
        var lines = settlements.lines(settlementId);
        if (lines.isEmpty())
            return List.of();
        for (var line : lines)
            lockOrder(line.orderId());
        var cases = afterSales.casesByOrder(lines.stream().map(ManualSettlementMapper.Line::orderId).toList());
        if (cases.isEmpty())
            return List.of();

        var accounted = settlements.accountedRefunds(settlementId);
        var pending = new LinkedHashMap<ManualSettlementMapper.Line, List<AfterSaleSettlementFacts.Case>>();
        for (var line : lines) {
            var refunds = cases.getOrDefault(line.orderId(), List.of()).stream()
                    .filter(sale -> "REFUNDED".equals(sale.status()))
                    .filter(sale -> !accounted.contains(new AccountedRefund(line.id(), sale.id())))
                    .toList();
            if (!refunds.isEmpty())
                pending.put(line, refunds);
        }
        if (pending.isEmpty())
            return List.of();
        var promotions = marketing.snapshots(pending.keySet().stream().map(ManualSettlementMapper.Line::orderId).toList());
        List<Refund> result = new ArrayList<>();
        for (var entry : pending.entrySet()) {
            var line = entry.getKey();
            var reversals = SettlementCalculation.byCase(promotions.get(line.orderId()));
            for (var sale : entry.getValue())
                result.add(new Refund(line.id(), sale, reversals.get(sale.id())));
        }
        return result;
    }
}
