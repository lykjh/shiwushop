package com.shiwushop.trade.mapper.shipment;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** 保存发货、收货及运单相关操作的审计事件。 */
public interface ShipmentAuditMapper {
    /** 写入指定运单的操作者、动作、摘要及发生时间。 */
    @Insert("""
            INSERT INTO audit_events (actor_user_id, action, target_type, target_id, summary, occurred_at)
            VALUES (#{actorUserId}, #{action}, 'SHIPMENT', #{shipmentId}, #{summary}, #{now})
            """)
    int record(@Param("actorUserId") Long actorUserId, @Param("action") String action,
               @Param("shipmentId") Long shipmentId, @Param("summary") String summary,
               @Param("now") LocalDateTime now);
}
