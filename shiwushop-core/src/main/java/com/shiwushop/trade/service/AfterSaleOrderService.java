package com.shiwushop.trade.service;

import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.trade.entity.shipment.Shipment;

/** 售后所需的订单事实及支付依据；售后不直接读取或写入交易 Mapper。 */
public interface AfterSaleOrderService {
    /** 按订单查询用于退款和权益冲回的订单项事实。 */
    java.util.List<com.shiwushop.member.dto.RewardLine> rewardLines(Long orderId);

    /** 按 ID 读取订单，供售后只读核对。 */
    Order find(Long orderId);

    /** 按订单 ID 加锁读取订单。 */
    Order lock(Long orderId);

    /** 按 ID 读取指定订单项。 */
    OrderItem item(Long orderItemId);

    /** 锁定并读取订单的首个运单。 */
    Shipment shipment(Long orderId);

    /** 列出指定订单的全部运单。 */
    java.util.List<Shipment> shipments(Long orderId);

    /** 统计指定订单项的已发货件数。 */
    int shippedQuantity(Long orderItemId);

    /** 读取指定运单内指定订单项的发货件数。 */
    int shipmentQuantity(Long shipmentId, Long orderItemId);

    /** 持有订单锁，直接零现金全退且未发货时停止后续履约。 */
    void stopZeroCashWhenFullyRefunded(Order order);

    /** 失败团已锁定订单，停止发货资格。 */
    void stopFailedGroupFulfillment(Long orderId);

    /** 返回成功且金额匹配的支付尝试，异常订单拒绝进入退款。 */
    PaymentAttempt paidAttempt(Order order);
}
