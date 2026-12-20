package com.shiwushop.aftersale.service.impl;

import com.shiwushop.marketing.service.MarketingOrderSettlement;

import com.shiwushop.common.BusinessException;
import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.aftersale.entity.AfterSaleItem;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.aftersale.entity.status.AfterSaleType;
import com.shiwushop.aftersale.mapper.AfterSaleItemMapper;
import lombok.RequiredArgsConstructor;
import com.shiwushop.trade.service.AfterSaleOrderService;
import com.shiwushop.product.service.ProductStockService;
import com.shiwushop.product.vo.stock.ReturnLine;
import com.shiwushop.product.service.ReviewService;
import com.shiwushop.member.service.MemberRewardService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 订单已经加锁，退货签收和首次退款成功分别触发对应的库存与权益变化。 */
@Component
@RequiredArgsConstructor
class RefundCompletion {
    private final AfterSaleItemMapper items;
    private final AfterSaleOrderService orderAccess;
    private final ProductStockService stock;
    private final ReviewService reviews;
    private final MemberRewardService memberRewards;
    private final MarketingOrderSettlement promotions;
    private final ShipmentService shipments;

    void receivedRestockable(Order order, AfterSaleCase sale) {
        if ("NORMAL".equals(order.getBusinessType()))
            restoreStock(sale, originals(order), "RETURN_RECEIPT");
    }

    void complete(Order order, AfterSaleCase sale) {
        applyRefund(order, sale);
        orderAccess.stopZeroCashWhenFullyRefunded(order);
        shipments.reconcileReceiptAfterRefund(order.getId());
    }

    /** 未发货取消由交易模块在同一事务中统一停止履约。 */
    void applyRefund(Order order, AfterSaleCase sale) {
        memberRewards.refundConfirmed(order.getUserId(), order.getId(), sale.getId(),
                orderAccess.rewardLines(order.getId()));
        var originals = originals(order);
        for (var line : items.refundedQuantitiesForUpdate(sale.getId())) {
            OrderItem original = original(originals, line.orderItemId());
            reviews.excludeFullyRefunded(line.orderItemId(), line.quantity(), original.getQuantity());
        }
        if (sale.getType() == AfterSaleType.REFUND_ONLY && "NORMAL".equals(order.getBusinessType()))
            restoreStock(sale, originals, "REFUND_SUCCESS");
        if (Integer.valueOf(1).equals(order.getPricingVersion()))
            promotions.refund(order.getId(), sale.getId());
    }

    private Map<Long, OrderItem> originals(Order order) {
        return orderAccess.itemsForOrder(order.getId()).stream()
                .collect(Collectors.toMap(OrderItem::getId, Function.identity()));
    }

    private OrderItem original(Map<Long, OrderItem> originals, Long itemId) {
        OrderItem item = originals.get(itemId);
        if (item == null)
            throw new BusinessException(409, "售后商品与原订单不匹配");
        return item;
    }

    private void restoreStock(AfterSaleCase sale, Map<Long, OrderItem> originals, String operation) {
        var returns = new ArrayList<ReturnLine>();
        for (AfterSaleItem line : items.selectForCase(sale.getId())) {
            if (sale.getType() == AfterSaleType.REFUND_ONLY && !"UNSHIPPED".equals(line.getSourceKind()))
                continue;
            OrderItem item = original(originals, line.getOrderItemId());
            returns.add(new ReturnLine(item.getSkuId(), item.getId(), line.getQuantity(),
                    operation + ":" + sale.getId() + ":" + item.getId()));
        }
        stock.returnRefund(returns);
    }
}
