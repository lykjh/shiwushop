package com.shiwushop.trade.service;

import com.shiwushop.member.dto.RewardLine;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.trade.entity.shipment.ShipmentAllocation;
import com.shiwushop.trade.entity.shipment.Shipment;

import java.util.List;

/** 售后所需的订单事实及支付依据；售后不直接读取或写入交易 Mapper。 */
public interface AfterSaleOrderService {
    /** 按订单查询用于退款和权益冲回的订单项事实。 */
    List<RewardLine> rewardLines(Long orderId);

    /** 按 ID 读取订单，供售后只读核对。 */
    Order find(Long orderId);

    /** 按订单 ID 加锁读取订单。 */
    Order lock(Long orderId);

    List<OrderItem> itemsForOrder(Long orderId);

    /** 锁定并读取订单的首个运单。 */
    Shipment shipment(Long orderId);

    /** 一次读取每件商品在各包裹的实际分配和确认时间。 */
    List<ShipmentAllocation> allocations(Long orderId);

    /** 持有订单锁，直接零现金全退且未发货时停止后续履约。 */
    void stopZeroCashWhenFullyRefunded(Order order);

    /** 失败团已锁定订单，停止发货资格。 */
    void stopFailedGroupFulfillment(Long orderId);

    /** 返回成功且金额匹配的支付尝试，异常订单拒绝进入退款。 */
    PaymentAttempt paidAttempt(Order order);
}
