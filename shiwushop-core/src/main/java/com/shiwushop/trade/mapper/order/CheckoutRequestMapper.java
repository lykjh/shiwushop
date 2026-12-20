package com.shiwushop.trade.mapper.order;

import com.shiwushop.trade.entity.order.Order;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** 保存结算请求的幂等状态及它创建的订单。 */
public interface CheckoutRequestMapper {
    record Request(long id, String requestHash, String status) {}


    /** 按用户和请求键登记正在处理的结算请求及参数摘要。 */
    @Insert("""
            INSERT INTO checkout_requests (user_id, idempotency_key, request_hash, status)
            VALUES (#{userId}, #{key}, #{hash}, 'PROCESSING')
            """)
    int insertProcessing(@Param("userId") Long userId, @Param("key") String key,
                         @Param("hash") byte[] hash);

    /** 按用户和请求键加锁读取结算请求。 */
    Request selectForUpdate(@Param("userId") Long userId, @Param("key") String key);

    /** 按用户和请求键读取已经存在的结算记录。 */
    Request selectExisting(@Param("userId") Long userId, @Param("key") String key);

    /** 将生成的订单关联到本次结算请求。 */
    @Insert("INSERT INTO checkout_request_orders (checkout_request_id, order_id) VALUES (#{requestId}, #{orderId})")
    int linkOrder(@Param("requestId") Long requestId, @Param("orderId") Long orderId);

    /** 将指定结算请求标记为已完成。 */
    @Update("UPDATE checkout_requests SET status = 'COMPLETED' WHERE id = #{requestId}")
    int markCompleted(@Param("requestId") Long requestId);

    /** 查询本次结算请求关联的订单。 */
    List<Order> selectOrders(@Param("requestId") Long requestId);
}
