package com.shiwushop.trade.settlement.impl;

import com.shiwushop.marketing.service.MarketingSettlementFacts.Reversal;
import com.shiwushop.marketing.service.MarketingSettlementFacts.Totals;
import com.shiwushop.trade.settlement.AfterSaleSettlementFacts.Case;
import com.shiwushop.trade.settlement.mapper.ManualSettlementMapper.ItemFacts;
import com.shiwushop.trade.vo.order.OrderFulfillmentVO;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** V42 已持久化的 SHA-256 编码。字段顺序、金额精度、null 文本和 UTF-8 字节长度都是协议的一部分。 */
final class SettlementDigest {
    private SettlementDigest() {
    }

    static byte[] source(SettlementCalculation facts) {
        var order = facts.order();
        var payment = facts.payment();
        var parts = new ArrayList<>(List.of(order.getId().toString(), order.getStatus().name(),
                order.getSettlementKind(), Objects.toString(order.getFulfillmentState()),
                progress(facts.progress()), order.getTotalAmount().toPlainString(),
                Objects.toString(order.getOriginalAmount()), order.getDiscountAmount().toPlainString(),
                order.getPlatformSubsidyAmount().toPlainString(), Objects.toString(order.getFullyReceivedAt()),
                Objects.toString(order.getShopOwnerUserIdAtOrder()), Objects.toString(order.getPricingVersion()),
                Objects.toString(payment == null ? null : payment.id()),
                Objects.toString(payment == null ? null : payment.amount()),
                totals(facts.promotion()), items(facts.items())));
        // 查询按售后单 ID 升序返回。未退款的申请也参与来源校验。
        for (Case sale : facts.cases()) {
            parts.add(afterSale(sale));
            parts.add(reversal(facts.reversals().get(sale.id())));
        }
        return hash(parts);
    }

    private static String progress(OrderFulfillmentVO p) {
        return "OrderFulfillmentVO(totalQuantity=" + p.getTotalQuantity()
                + ", shippedQuantity=" + p.getShippedQuantity() + ", confirmedQuantity=" + p.getConfirmedQuantity()
                + ", refundedUnshippedQuantity=" + p.getRefundedUnshippedQuantity()
                + ", refundedShippedQuantity=" + p.getRefundedShippedQuantity()
                + ", refundedConfirmedQuantity=" + p.getRefundedConfirmedQuantity()
                + ", unknownRefundedQuantity=" + p.getUnknownRefundedQuantity()
                + ", unresolvedAllocationCount=" + p.getUnresolvedAllocationCount() + ")";
    }

    private static String totals(Totals t) {
        return "Totals[cashDiscount=" + t.cashDiscount() + ", cashPlatform=" + t.cashPlatform()
                + ", cashMerchant=" + t.cashMerchant() + ", costPlatform=" + t.costPlatform()
                + ", costRows=" + t.costRows() + ", giftCostRows=" + t.giftCostRows()
                + ", pointCostRows=" + t.pointCostRows() + ", invalidCostRows=" + t.invalidCostRows() + "]";
    }

    private static String items(ItemFacts i) {
        return "ItemFacts[itemCount=" + i.itemCount() + ", giftItems=" + i.giftItems()
                + ", redeemItems=" + i.redeemItems() + ", missingPayableItems=" + i.missingPayableItems()
                + ", payableTotal=" + i.payableTotal() + "]";
    }

    private static String afterSale(Case c) {
        return "Case[id=" + c.id() + ", status=" + c.status() + ", requestedCash=" + c.requestedCash()
                + ", successfulCash=" + c.successfulCash() + ", unresolvedAttempts=" + c.unresolvedAttempts()
                + ", itemCount=" + c.itemCount() + "]";
    }

    private static String reversal(Reversal r) {
        if (r == null)
            return "null";
        return "Reversal[caseId=" + r.caseId() + ", baseCash=" + r.baseCash()
                + ", cashPlatform=" + r.cashPlatform() + ", costPlatform=" + r.costPlatform()
                + ", baseRows=" + r.baseRows() + ", itemRows=" + r.itemRows() + ", pendingRows=" + r.pendingRows() + "]";
    }

    static byte[] hash(List<String> parts) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String part : parts) {
                byte[] value = Objects.toString(part, "<null>").getBytes(StandardCharsets.UTF_8);
                digest.update(Integer.toString(value.length).getBytes(StandardCharsets.US_ASCII));
                digest.update((byte) ':');
                digest.update(value);
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static byte[] hash(String... parts) {
        return hash(Arrays.asList(parts));
    }
}
