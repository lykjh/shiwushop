package com.shiwushop.trade.vo.shipment;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @param shipmentId 运单或包裹 ID
 * @param orderId 订单 ID
 * @param status 发货包裹当前的状态
 * @param carrierName 运单上的承运商名称
 * @param trackingNo 承运商提供的物流单号
 * @param shippedAt 订单包裹实际发货时间
 * @param simulatedInTransitAt 模拟运输节点时间
 * @param carrierSignedAt 物流签收时间
 * @param autoConfirmAt 包裹预定自动确认收货的时间
 * @param confirmedAt 业务确认完成的时间
 * @param confirmSource 确认收货的来源，例如买家操作或超时处理
 * @param items 当前返回的明细列表
 * @param simulationEnabled 当前环境是否提供模拟物流入口
 */
public record ShipmentVO(
    /** 关联发货包裹 ID。 */
    Long shipmentId,
    /** 关联订单 ID。 */
    Long orderId,
    /** 包裹状态：SHIPPED 已发货、CONFIRMED 已收货。 */
    String status,
    /** 物流承运商名称。 */
    String carrierName,
    /** 物流运单号。 */
    String trackingNo,
    /** 包裹发货时间。 */
    LocalDateTime shippedAt,
    LocalDateTime simulatedInTransitAt,
    LocalDateTime carrierSignedAt,
    /** 该包裹签收后 3 天的自动收货截止时间。 */
    LocalDateTime autoConfirmAt,
    /** 包裹确认收货时间。 */
    LocalDateTime confirmedAt,
    /** 确认收货来源：BUYER 买家、SYSTEM 系统自动确认。 */
    String confirmSource,
    /** 当前对象的明细列表。 */
    List<Item> items,
    boolean simulationEnabled
) {
    /**
     * @param orderItemId 订单明细项 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     */
    public record Item(
        /** 关联订单明细 ID。 */
        Long orderItemId,
        /** 商品件数。 */
        int quantity
    ) {
    }
}
