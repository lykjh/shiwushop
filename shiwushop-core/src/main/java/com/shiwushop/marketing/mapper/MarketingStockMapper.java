package com.shiwushop.marketing.mapper;

import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

/** 维护活动库存池余额及划转、占用与消耗流水。 */
public interface MarketingStockMapper {
    /**
     * @param activityId 营销活动 ID
     * @param skuId 商品 SKU ID
     * @param status 活动库存池当前的状态
     */
    record Scope(Long activityId, Long skuId, String status) {
    }

    /**
     * @param id 活动库存池 ID
     * @param activitySkuId 活动 SKU ID
     * @param allocatedQty 累计划拨到活动库存池的件数
     * @param availableQty 当前可使用的库存件数
     * @param heldQty 活动库存已占用的件数
     * @param consumedQty 活动库存累计消耗件数
     * @param returnedToNormalQty 从活动库存池累计退回普通库存的件数
     */
    record Balance(Long id, Long activitySkuId, int allocatedQty, int availableQty, int heldQty,
                   int consumedQty, int returnedToNormalQty) {
    }

    /**
     * @param id 活动库存池 ID
     * @param poolId 活动库存池 ID
     * @param normalMovementId 与本次活动划转关联的普通库存流水 ID
     * @param actorUserId 执行该操作的用户 ID
     * @param reason 活动库存池此次处理或状态变化的原因
     * @param operationReason 本次操作的原因
     * @param allocatedDelta 活动库存已划拨数量的变化量
     * @param availableDelta 可用余额或数量的变化量
     * @param returnedDelta 退回数量在本次操作中的变化量
     */
    record TransferEntry(Long id, Long poolId, Long normalMovementId, Long actorUserId, String reason,
                         String operationReason, int allocatedDelta, int availableDelta, int returnedDelta) {
    }

    /**
     * @param id 活动库存池 ID
     * @param activitySkuId 活动 SKU ID
     * @param skuId 商品 SKU ID
     * @param allocatedQty 累计划拨到活动库存池的件数
     * @param availableQty 当前可使用的库存件数
     * @param heldQty 活动库存已占用的件数
     * @param consumedQty 活动库存累计消耗件数
     * @param returnedToNormalQty 从活动库存池累计退回普通库存的件数
     */
    record PoolRow(Long id, Long activitySkuId, Long skuId, int allocatedQty, int availableQty,
                   int heldQty, int consumedQty, int returnedToNormalQty) {
    }

    /**
     * @param id 活动库存池 ID
     * @param reason 活动库存池此次处理或状态变化的原因
     * @param allocatedDelta 活动库存已划拨数量的变化量
     * @param availableDelta 可用余额或数量的变化量
     * @param heldDelta 本次操作导致的占用余额变化量
     * @param consumedDelta 消耗数量在本次操作中的变化量
     * @param returnedDelta 退回数量在本次操作中的变化量
     * @param orderItemId 订单明细项 ID
     * @param participationId 营销活动参与记录 ID
     * @param createdAt 记录的创建时间
     */
    record EntryRow(Long id, String reason, int allocatedDelta, int availableDelta, int heldDelta,
                    int consumedDelta, int returnedDelta, Long orderItemId, Long participationId,
                    LocalDateTime createdAt) {
    }

    /** 统计活动在指定店铺范围内的适用 SKU 数。 */
    @Select("""
            <script>SELECT COUNT(*) FROM marketing_activity_skus s JOIN skus k ON k.id=s.sku_id
            JOIN products p ON p.id=k.product_id WHERE s.activity_id=#{activity}
            <if test='shop!=null'>AND p.shop_id=#{shop}</if></script>
            """)
    int scopeCount(@Param("activity") long activity, @Param("shop") Long shop);

    /** 查询活动 SKU 的库存池及各类库存余额。 */
    @Select("""
            <script>SELECT p.id,p.activity_sku_id,s.sku_id,p.allocated_qty,p.available_qty,p.held_qty,
              p.consumed_qty,p.returned_to_normal_qty
            FROM marketing_activity_skus s JOIN skus k ON k.id=s.sku_id
            JOIN products product ON product.id=k.product_id
            JOIN marketing_stock_pools p ON p.activity_sku_id=s.id
            WHERE s.activity_id=#{activity}
            <if test='shop!=null'>AND product.shop_id=#{shop}</if>
            ORDER BY s.id</script>
            """)
    List<PoolRow> pools(@Param("activity") long activity, @Param("shop") Long shop);

    /** 按活动 SKU 和游标查询库存流水及关联订单。 */
    @Select("""
            SELECT e.id,e.reason,e.allocated_delta,e.available_delta,e.held_delta,e.consumed_delta,
              e.returned_delta,e.order_item_id,e.participation_id,e.created_at
            FROM marketing_stock_entries e JOIN marketing_stock_pools p ON p.id=e.pool_id
            WHERE p.activity_sku_id=#{scope} AND (#{afterId} IS NULL OR e.id<#{afterId})
            ORDER BY e.id DESC LIMIT #{limit}
            """)
    List<EntryRow> entries(@Param("scope") long scope, @Param("afterId") Long afterId,
                           @Param("limit") int limit);

    /** 读取指定活动 SKU 的关联商品 SKU 和活动状态。 */
    @Select("SELECT s.activity_id,s.sku_id,a.status FROM marketing_activity_skus s " +
            "JOIN marketing_activities a ON a.id=s.activity_id WHERE s.id=#{id}")
    Scope scope(long id);

    /** 锁定并读取指定活动 SKU 和活动状态。 */
    @Select("SELECT s.activity_id,s.sku_id,a.status FROM marketing_activity_skus s " +
            "JOIN marketing_activities a ON a.id=s.activity_id WHERE s.id=#{id} FOR UPDATE")
    Scope lockScope(long id);

    /** 为指定活动 SKU 建立库存池，已存在时保持原池。 */
    @Insert("INSERT INTO marketing_stock_pools(activity_sku_id) VALUES(#{scope}) " +
            "ON DUPLICATE KEY UPDATE id=id")
    void ensurePool(long scope);

    /** 按活动 SKU 加锁读取库存池完整余额。 */
    @Select("SELECT id,activity_sku_id,allocated_qty,available_qty,held_qty,consumed_qty,returned_to_normal_qty " +
            "FROM marketing_stock_pools WHERE activity_sku_id=#{scope} FOR UPDATE")
    Balance lockBalance(long scope);

    /** 按操作键读取已存在的划转流水和关联普通库存流水。 */
    @Select("SELECT id,pool_id,normal_movement_id,actor_user_id,reason,operation_reason," +
            "allocated_delta,available_delta,returned_delta FROM marketing_stock_entries WHERE operation_key=#{key}")
    TransferEntry transferEntry(String key);

    /** 更新活动库存划转量、可用量和退回普通库存量。 */
    @Update("""
            UPDATE marketing_stock_pools SET allocated_qty=allocated_qty+#{allocated},
              available_qty=available_qty+#{available},returned_to_normal_qty=returned_to_normal_qty+#{returned},
              version=version+1 WHERE id=#{pool} AND available_qty+#{available}>=0
            """)
    int transfer(@Param("pool") long pool, @Param("allocated") int allocated,
                 @Param("available") int available, @Param("returned") int returned);

    /** 记录库存划转结果、操作人和对应普通库存流水。 */
    @Insert("""
            INSERT INTO marketing_stock_entries(pool_id,operation_key,reason,allocated_delta,available_delta,
              returned_delta,normal_movement_id,actor_user_id,operation_reason)
            VALUES(#{pool},#{key},#{reason},#{allocated},#{available},#{returned},#{movement},#{actor},#{detail})
            """)
    void recordTransfer(@Param("pool") long pool, @Param("key") String key, @Param("reason") String reason,
                        @Param("allocated") int allocated, @Param("available") int available,
                        @Param("returned") int returned, @Param("movement") long movement,
                        @Param("actor") long actor, @Param("detail") String detail);

    /**
     * @param id 活动库存池 ID
     * @param activitySkuId 活动 SKU ID
     */
    record Pool(Long id, Long activitySkuId) {
    }

    /**
     * @param poolId 活动库存池 ID
     * @param participationId 营销活动参与记录 ID
     * @param reason 活动库存池此次处理或状态变化的原因
     * @param availableDelta 可用余额或数量的变化量
     * @param heldDelta 本次操作导致的占用余额变化量
     * @param consumedDelta 消耗数量在本次操作中的变化量
     */
    record Entry(Long poolId, Long participationId, String reason, int availableDelta, int heldDelta,
                 int consumedDelta) {
    }

    /** 按活动 SKU 加锁读取库存池标识。 */
    @Select("SELECT id,activity_sku_id FROM marketing_stock_pools WHERE activity_sku_id=#{scope} FOR UPDATE")
    Pool lockPool(long scope);

    /** 按操作键查询库存占用或消耗流水。 */
    @Select("SELECT pool_id,participation_id,reason,available_delta,held_delta,consumed_delta " +
            "FROM marketing_stock_entries WHERE operation_key=#{key}")
    Entry entry(String key);

    /** 调整可用、占用和消耗库存，受非负余额约束。 */
    @Update("""
            UPDATE marketing_stock_pools SET available_qty=available_qty+#{available},
              held_qty=held_qty+#{held},consumed_qty=consumed_qty+#{consumed},version=version+1
            WHERE id=#{pool} AND available_qty+#{available}>=0 AND held_qty+#{held}>=0
              AND consumed_qty+#{consumed}>=0
            """)
    int change(@Param("pool") long pool, @Param("available") int available, @Param("held") int held,
               @Param("consumed") int consumed);

    /** 记录活动参与导致的库存余额变化。 */
    @Insert("""
            INSERT INTO marketing_stock_entries(pool_id,operation_key,reason,available_delta,held_delta,
              consumed_delta,participation_id)
            VALUES(#{pool},#{key},#{reason},#{available},#{held},#{consumed},#{participation})
            """)
    void record(@Param("pool") long pool, @Param("key") String key, @Param("reason") String reason,
                @Param("available") int available, @Param("held") int held, @Param("consumed") int consumed,
                @Param("participation") long participation);
}
