package com.shiwushop.trade.settlement.impl;

import com.shiwushop.marketing.service.MarketingSettlementFacts.Reversal;
import com.shiwushop.marketing.service.MarketingSettlementFacts.Snapshot;
import com.shiwushop.marketing.service.MarketingSettlementFacts.Totals;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.settlement.AfterSaleSettlementFacts.Case;
import com.shiwushop.trade.settlement.mapper.ManualSettlementMapper.ItemFacts;
import com.shiwushop.trade.settlement.mapper.ManualSettlementMapper.PaymentFact;
import com.shiwushop.trade.settlement.vo.SettlementView.Candidate;
import com.shiwushop.trade.vo.order.OrderFulfillmentVO;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只使用已冻结的订单、履约、支付与冲回事实。预览与持锁复核使用同一套规则。 */
record SettlementCalculation(Order order, OrderFulfillmentVO progress, ItemFacts items, List<Case> cases,
                             Totals promotion, Map<Long, Reversal> reversals, PaymentFact payment) {
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final Set<String> OPEN = Set.of("REQUESTED", "WAITING_RETURN", "WAITING_RECEIPT", "REFUNDING");

    record Quote(Candidate candidate, BigDecimal cashPaid, BigDecimal cashRefunded, BigDecimal subsidy,
                 BigDecimal reversal, BigDecimal cost, BigDecimal costReversal, SettlementCalculation source,
                 List<Long> includedRefunds) {
        // 只有建单和重新核验才需要计算摘要。
        byte[] sourceHash() {
            return SettlementDigest.source(source);
        }
    }

    private static LocalDateTime due(Order order) {
        return order.getFullyReceivedAt() == null ? null : order.getFullyReceivedAt().plusDays(7);
    }

    static Quote ineligible(Order order, LocalDateTime now) {
        List<String> missing = new ArrayList<>();
        if (order.getStatus() != OrderStatus.PAID)
            missing.add("ORDER_NOT_PAID");
        LocalDateTime due = due(order);
        if (due == null)
            missing.add("FULL_RECEIPT_MISSING");
        else if (now.isBefore(due))
            missing.add("SEVEN_DAYS_NOT_REACHED");
        return missing.isEmpty() ? null : blocked(order, missing);
    }

    static boolean received(OrderFulfillmentVO progress) {
        if (progress == null)
            return false;
        String state = progress.getReceiptProgress();
        return "RECEIVED".equals(state) || "NO_REMAINING".equals(state);
    }

    static Quote blocked(Order order, List<String> missing) {
        return new Quote(new Candidate(order.getId(), order.getShopId(), order.getShopOwnerUserIdAtOrder(),
                due(order), "INELIGIBLE", null, List.copyOf(missing)), ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, null, List.of());
    }

    static Map<Long, Reversal> byCase(Snapshot snapshot) {
        var result = new HashMap<Long, Reversal>();
        for (var reversal : snapshot.reversals())
            result.put(reversal.caseId(), reversal);
        return result;
    }

    static boolean complete(Case sale, Reversal share) {
        return share != null && share.pendingRows() == 0 && share.baseRows() == sale.itemCount()
                && share.baseCash().compareTo(sale.requestedCash()) == 0;
    }

    static Quote checkAfterSales(Order order, String ownershipEvidence, ItemFacts items, List<Case> cases) {
        boolean unresolved = cases.stream().anyMatch(c -> c.unresolvedAttempts() > 0);
        boolean open = cases.stream().anyMatch(c -> OPEN.contains(c.status()));
        if (!unresolved && !open)
            return null;
        var missing = missingEvidence(order, ownershipEvidence, items);
        if (unresolved)
            missing.add("REFUND_RESULT_UNRESOLVED");
        if (open)
            missing.add("AFTER_SALE_IN_PROGRESS");
        return blocked(order, missing);
    }

    private static List<String> missingEvidence(Order order, String ownershipEvidence, ItemFacts items) {
        var missing = new ArrayList<String>();
        if (order.getShopOwnerUserIdAtOrder() == null && (ownershipEvidence == null || ownershipEvidence.isBlank()))
            missing.add("ORDER_OWNER_SNAPSHOT_MISSING");
        if (items.itemCount() == 0)
            missing.add("ORDER_ITEMS_MISSING");
        return missing;
    }

    Quote quote(String ownershipEvidence) {
        var missing = missingEvidence(order, ownershipEvidence, items);
        BigDecimal cashPaid = paid(missing);
        checkPricing(missing);
        BigDecimal refunded = ZERO;
        BigDecimal reversal = ZERO;
        BigDecimal costReversal = ZERO;
        var included = new ArrayList<Long>();
        for (Case sale : cases) {
            if (!"REFUNDED".equals(sale.status())) {
                if (sale.successfulCash().signum() != 0)
                    missing.add("REFUND_STATUS_MISMATCH");
                continue;
            }
            included.add(sale.id());
            if (sale.requestedCash().compareTo(sale.successfulCash()) != 0)
                missing.add("SUCCESSFUL_REFUND_MISMATCH");
            refunded = refunded.add(sale.successfulCash());
            if (!hasFrozenPricing())
                continue;
            var share = reversals.get(sale.id());
            if (!complete(sale, share)) {
                missing.add("REFUND_ALLOCATION_MISSING_OR_PENDING");
                continue;
            }
            reversal = reversal.add(share.cashPlatform());
            costReversal = costReversal.add(share.costPlatform());
        }
        if (refunded.compareTo(cashPaid) > 0 || reversal.compareTo(promotion.cashPlatform()) > 0
                || costReversal.compareTo(promotion.costPlatform()) > 0)
            missing.add("SOURCE_AMOUNT_NOT_CONSERVED");
        BigDecimal payable = cashPaid.subtract(refunded).add(promotion.cashPlatform())
                .subtract(reversal).add(promotion.costPlatform()).subtract(costReversal);
        if (payable.signum() < 0)
            missing.add("NEGATIVE_PAYABLE");
        String state = payable.signum() == 0 ? "NO_PAYMENT" : "PAYABLE";
        var candidate = new Candidate(order.getId(), order.getShopId(), order.getShopOwnerUserIdAtOrder(),
                due(order), missing.isEmpty() ? state : "REVIEW_REQUIRED",
                missing.isEmpty() ? payable : null, List.copyOf(missing));
        return new Quote(candidate, cashPaid, refunded, promotion.cashPlatform(), reversal,
                promotion.costPlatform(), costReversal, this, List.copyOf(included));
    }

    private BigDecimal paid(List<String> missing) {
        if (!"CASH".equals(order.getSettlementKind())) {
            if (payment != null || order.getTotalAmount().signum() != 0)
                missing.add("NON_CASH_PAYMENT_MISMATCH");
            return ZERO;
        }
        if (payment != null && payment.amount().compareTo(order.getTotalAmount()) == 0)
            return payment.amount();
        missing.add("SUCCESSFUL_PAYMENT_MISSING_OR_MISMATCH");
        return ZERO;
    }

    private boolean hasFrozenPricing() {
        return Integer.valueOf(1).equals(order.getPricingVersion());
    }

    private void checkPricing(List<String> missing) {
        if (hasFrozenPricing()) {
            if (order.getOriginalAmount() == null
                    || order.getOriginalAmount().subtract(order.getDiscountAmount()).compareTo(order.getTotalAmount()) != 0
                    || promotion.cashDiscount().compareTo(order.getDiscountAmount()) != 0
                    || promotion.cashPlatform().compareTo(order.getPlatformSubsidyAmount()) != 0
                    || promotion.cashPlatform().add(promotion.cashMerchant()).compareTo(promotion.cashDiscount()) != 0
                    || items.missingPayableItems() != 0 || items.payableTotal().compareTo(order.getTotalAmount()) != 0)
                missing.add("ORIGINAL_ALLOCATION_MISMATCH");
        } else if (!"CASH".equals(order.getSettlementKind()) || order.getDiscountAmount().signum() != 0
                || order.getPlatformSubsidyAmount().signum() != 0) {
            missing.add("LEGACY_PRICING_SNAPSHOT_MISSING");
        }
        if (items.giftItems() > promotion.giftCostRows() || items.redeemItems() > promotion.pointCostRows()
                || ("POINTS".equals(order.getSettlementKind()) && promotion.pointCostRows() == 0)
                || promotion.invalidCostRows() > 0)
            missing.add("FROZEN_SUPPLY_COST_MISSING");
    }
}
