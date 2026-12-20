package com.shiwushop.trade.mapper.shipment;

import com.shiwushop.trade.dto.shipment.ShipmentPackageCreateDTO;
import com.shiwushop.trade.entity.shipment.ShipmentAllocation;
import com.shiwushop.trade.entity.shipment.ShipmentItem;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/** 保存包裹明细，并按退款结果核算应发和已收件数。 */
public interface ShipmentItemMapper {
    @Insert("""
            <script>
            INSERT INTO shipment_items (shipment_id,order_item_id,quantity) VALUES
            <foreach collection="lines" item="line" separator=",">
                (#{shipmentId},#{line.orderItemId},#{line.quantity})
            </foreach>
            </script>
            """)
    int insertLines(@Param("shipmentId") Long shipmentId, @Param("lines") List<ShipmentPackageCreateDTO.Item> lines);

    /** 按订单项 ID 顺序读取包裹明细。 */
    @Select("SELECT shipment_id AS shipmentId,order_item_id AS orderItemId,quantity "
            + "FROM shipment_items WHERE shipment_id=#{shipmentId} ORDER BY order_item_id")
    List<ShipmentItem> selectForShipment(@Param("shipmentId") Long shipmentId);

    record Shippable(Long orderItemId, int quantity) {}

    /** 分别合计发货和未发货退款，避免同一商品的多个包裹与多个退款相乘。 */
    @Select("""
            SELECT i.id AS order_item_id,
                   i.quantity - COALESCE(sent.quantity, 0) - COALESCE(refunded.quantity, 0) AS quantity
            FROM order_items i
            LEFT JOIN (
                SELECT si.order_item_id, SUM(si.quantity) AS quantity
                FROM shipments s JOIN shipment_items si ON si.shipment_id=s.id
                WHERE s.order_id=#{orderId} GROUP BY si.order_item_id
            ) sent ON sent.order_item_id=i.id
            LEFT JOIN (
                SELECT ai.order_item_id, SUM(ai.quantity) AS quantity
                FROM after_sale_cases c JOIN after_sale_items ai ON ai.case_id=c.id
                WHERE c.order_id=#{orderId} AND c.status='REFUNDED' AND ai.source_kind='UNSHIPPED'
                GROUP BY ai.order_item_id
            ) refunded ON refunded.order_item_id=i.id
            WHERE i.order_id=#{orderId} ORDER BY i.id
            """)
    List<Shippable> availableForOrder(@Param("orderId") Long orderId);

    @Select("""
            SELECT i.shipment_id, i.order_item_id, i.quantity, s.allocation_state, s.status, s.confirmed_at
            FROM shipments s JOIN shipment_items i ON i.shipment_id=s.id
            WHERE s.order_id=#{orderId} ORDER BY s.id, i.order_item_id
            """)
    List<ShipmentAllocation> allocations(@Param("orderId") Long orderId);

    /** 计算订单扣除已退款数量后仍应履约的件数。 */
    @Select("SELECT COALESCE(SUM(i.quantity),0)-COALESCE((SELECT SUM(ai.quantity) "
            + "FROM after_sale_items ai JOIN after_sale_cases c ON c.id=ai.case_id AND c.status='REFUNDED' "
            + "JOIN order_items oi ON oi.id=ai.order_item_id "
            + "WHERE oi.order_id=#{orderId}),0) FROM order_items i WHERE i.order_id=#{orderId}")
    int requiredQuantity(@Param("orderId") Long orderId);

    /** 计算订单已确认收货的有效件数，扣除相应已退款数量。 */
    @Select("SELECT COALESCE((SELECT SUM(si.quantity) FROM shipment_items si "
            + "JOIN shipments s ON s.id=si.shipment_id AND s.status='CONFIRMED' "
            + "WHERE s.order_id=#{orderId}),0)-COALESCE((SELECT SUM(ai.quantity) "
            + "FROM after_sale_items ai JOIN after_sale_cases c ON c.id=ai.case_id AND c.status='REFUNDED' "
            + "JOIN shipments s ON s.id=ai.source_shipment_id AND s.status='CONFIRMED' "
            + "WHERE s.order_id=#{orderId}),0)")
    int confirmedEffectiveQuantity(@Param("orderId") Long orderId);

    /** 计算单个包裹扣除已退款数量后的有效件数。 */
    @Select("SELECT COALESCE(SUM(si.quantity),0)-COALESCE((SELECT SUM(ai.quantity) "
            + "FROM after_sale_items ai JOIN after_sale_cases c ON c.id=ai.case_id AND c.status='REFUNDED' "
            + "WHERE ai.source_shipment_id=#{shipmentId}),0) "
            + "FROM shipment_items si WHERE si.shipment_id=#{shipmentId}")
    int packageEffectiveQuantity(@Param("shipmentId") Long shipmentId);

    /** 读取订单仍含有效商品的已收货包裹中最晚的确认时间。 */
    @Select("SELECT MAX(s.confirmed_at) FROM shipments s WHERE s.order_id=#{orderId} "
            + "AND s.status='CONFIRMED' AND EXISTS (SELECT 1 FROM shipment_items si "
            + "WHERE si.shipment_id=s.id AND si.quantity>COALESCE((SELECT SUM(ai.quantity) "
            + "FROM after_sale_items ai JOIN after_sale_cases c ON c.id=ai.case_id AND c.status='REFUNDED' "
            + "WHERE ai.source_shipment_id=s.id AND ai.order_item_id=si.order_item_id),0))")
    LocalDateTime lastEffectiveConfirmation(@Param("orderId") Long orderId);
}
