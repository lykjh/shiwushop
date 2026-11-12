package com.shiwushop.product.mapper.product;

import com.shiwushop.product.dto.inventory.InventoryMovementQuery;
import com.shiwushop.product.vo.inventory.InventoryMovementVO;
import com.shiwushop.product.entity.inventory.MarketingInventoryMovement;

import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Options;

/** 保存和查询 SKU 的各类库存增减流水。 */
public interface InventoryMovementMapper {
    /** 按操作键读取既有的营销库存划转流水。 */
    @Select("SELECT id,sku_id,activity_sku_id,actor_user_id,reason,delta,balance_after,operation_key " +
            "FROM inventory_movements WHERE operation_key=#{operationKey}")
    MarketingInventoryMovement selectMarketingByKey(@Param("operationKey") String operationKey);

    /** 写入普通 SKU 与活动库存划转产生的库存变化。 */
    @Insert("INSERT INTO inventory_movements(sku_id,activity_sku_id,actor_user_id,reason,delta,balance_after,operation_key) " +
            "VALUES(#{skuId},#{activitySkuId},#{actorUserId},#{reason},#{delta},#{balanceAfter},#{operationKey})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertMarketing(MarketingInventoryMovement movement);
    /** 按 SKU、原因和游标查询库存变化记录。 */
    @Select("""
            <script>
            SELECT id, reason, delta, balance_after, order_item_id, created_at
            FROM inventory_movements WHERE sku_id = #{skuId}
            <if test="query.reason != null">AND reason = #{query.reason}</if>
            <if test="query.createdFrom != null">AND created_at &gt;= #{query.createdFrom}</if>
            <if test="query.createdTo != null">AND created_at &lt; #{query.createdTo}</if>
            <if test="query.afterId != null">AND id &lt; #{query.afterId}</if>
            ORDER BY id DESC LIMIT #{limit}
            </script>
            """)
    List<InventoryMovementVO> selectPage(@Param("skuId") Long skuId,
                                         @Param("query") InventoryMovementQuery query, @Param("limit") int limit);

    /** 记录商家调整后的库存变化量及余额。 */
    @Insert("""
            INSERT INTO inventory_movements (sku_id, reason, delta, balance_after, operation_key)
            VALUES (#{skuId}, 'MERCHANT_ADJUST', #{delta}, #{balanceAfter}, #{operationKey})
            """)
    int insertMerchantAdjust(@Param("skuId") Long skuId, @Param("delta") int delta,
                             @Param("balanceAfter") int balanceAfter,
                             @Param("operationKey") String operationKey);

    /** 记录指定订单项导致的库存扣减和扣减后余额。 */
    @Insert("""
            INSERT INTO inventory_movements (sku_id, order_item_id, reason, delta, balance_after, operation_key)
            VALUES (#{skuId}, #{orderItemId}, 'ORDER_DEDUCT', #{delta}, #{balanceAfter}, #{operationKey})
            """)
    int insertOrderDeduct(@Param("skuId") Long skuId, @Param("orderItemId") Long orderItemId,
                          @Param("delta") int delta, @Param("balanceAfter") int balanceAfter,
                          @Param("operationKey") String operationKey);

    /** 记录取消订单后的库存返还及返还后余额。 */
    @Insert("""
            INSERT INTO inventory_movements (sku_id, order_item_id, reason, delta, balance_after, operation_key)
            VALUES (#{skuId}, #{orderItemId}, 'ORDER_CANCEL_RETURN', #{quantity}, #{balanceAfter}, #{operationKey})
            """)
    int insertOrderCancelReturn(@Param("skuId") Long skuId, @Param("orderItemId") Long orderItemId,
                                @Param("quantity") int quantity, @Param("balanceAfter") int balanceAfter,
                                @Param("operationKey") String operationKey);

    /** 记录退款后的库存返还及返还后余额。 */
    @Insert("""
            INSERT INTO inventory_movements (sku_id, order_item_id, reason, delta, balance_after, operation_key)
            VALUES (#{skuId}, #{orderItemId}, 'REFUND_RETURN', #{quantity}, #{balanceAfter}, #{operationKey})
            """)
    int insertRefundReturn(@Param("skuId") Long skuId, @Param("orderItemId") Long orderItemId,
                           @Param("quantity") int quantity, @Param("balanceAfter") int balanceAfter,
                           @Param("operationKey") String operationKey);
}
