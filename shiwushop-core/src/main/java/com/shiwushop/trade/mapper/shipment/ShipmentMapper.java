package com.shiwushop.trade.mapper.shipment;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.trade.entity.shipment.Shipment;
import com.shiwushop.trade.entity.status.ConfirmSource;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 读写订单包裹、收货状态和自动确认收货待处理数据。 */
public interface ShipmentMapper extends BaseMapper<Shipment> {
    /** 按 ID 顺序读取订单的首个包裹。 */
    Shipment selectByOrderId(@Param("orderId") Long orderId);

    /** 按 ID 顺序锁定并读取订单的首个包裹。 */
    Shipment selectByOrderIdForUpdate(@Param("orderId") Long orderId);

    /** 按 ID 顺序列出订单的全部包裹。 */
    @Select("SELECT * FROM shipments WHERE order_id=#{orderId} ORDER BY id")
    List<Shipment> selectAllByOrderId(@Param("orderId") Long orderId);

    /** 按包裹 ID 加锁读取运单。 */
    @Select("SELECT * FROM shipments WHERE id=#{shipmentId} FOR UPDATE")
    Shipment selectByIdForUpdate(@Param("shipmentId") Long shipmentId);

    /** 按订单和请求键加锁读取已经登记的运单。 */
    @Select("SELECT * FROM shipments WHERE order_id=#{orderId} AND request_key=#{requestKey} FOR UPDATE")
    Shipment selectByRequestKeyForUpdate(@Param("orderId") Long orderId,
                                         @Param("requestKey") String requestKey);

    /** 统计指定订单的包裹数。 */
    @Select("SELECT COUNT(*) FROM shipments WHERE order_id=#{orderId}")
    int countByOrderId(@Param("orderId") Long orderId);

    /** 统计订单仍需要核对商品分配的包裹数。 */
    @Select("SELECT COUNT(*) FROM shipments WHERE order_id=#{orderId} AND allocation_state='NEEDS_REVIEW'")
    int unresolvedAllocationCount(@Param("orderId") Long orderId);

    /** 仅给仍为已发货的包裹登记确认方式及时间。 */
    int confirm(@Param("shipmentId") Long shipmentId, @Param("source") ConfirmSource source,
                @Param("now") LocalDateTime now);

    @Update("UPDATE shipments SET simulated_in_transit_at=#{at} WHERE id=#{shipmentId}")
    int recordSimulatedTransit(@Param("shipmentId") Long shipmentId, @Param("at") LocalDateTime at);

    @Update("UPDATE shipments SET carrier_signed_at=#{at}, auto_confirm_at=#{deadline} WHERE id=#{shipmentId}")
    int recordCarrierSigning(@Param("shipmentId") Long shipmentId, @Param("at") LocalDateTime at,
                             @Param("deadline") LocalDateTime deadline);

    /** 按截止时间和 ID 分批读取符合自动收货条件的包裹。 */
    List<Long> selectDueIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 同一时刻的积压数量和最老一笔的超期秒数。没有积压时秒数为 null。 */
    record DueBacklog(long overdueCount, Long oldestSeconds) {}

    DueBacklog dueBacklog(@Param("now") LocalDateTime now);

    /** 汇总指定订单渠道已确认成功的退款金额。 */
    BigDecimal refundedAmount(@Param("orderId") Long orderId);

    /** 统计指定订单仍处于办理过程的售后申请。 */
    int unresolvedAfterSaleCount(@Param("orderId") Long orderId);
}
