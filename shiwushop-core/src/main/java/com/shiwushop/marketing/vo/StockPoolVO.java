package com.shiwushop.marketing.vo;

/**
 * @param activitySkuId 活动 SKU ID
 * @param poolId 活动库存池 ID
 * @param skuId 商品 SKU ID
 * @param allocatedQuantity 累计划拨到活动库存池的件数
 * @param availableQuantity 当前可使用的库存件数
 * @param heldQuantity 活动库存已占用的件数
 * @param consumedQuantity 活动库存累计消耗件数
 * @param returnedToNormalQuantity 从活动库存池累计退回普通库存的件数
 */
public record StockPoolVO(
    /** 活动商品范围记录 ID，不是 SKU ID。 */
    long activitySkuId,
    /** 活动库存池 ID。 */
    long poolId,
    /** 商品规格（SKU）ID。 */
    long skuId,
    /** 累计划入活动库存池的件数。 */
    int allocatedQuantity,
    /** 活动库存池中可用件数。 */
    int availableQuantity,
    /** 活动参与或订单已占用的库存件数。 */
    int heldQuantity,
    /** 活动库存池中累计已消耗件数。 */
    int consumedQuantity,
    /** 已从活动库存池退回普通库存的件数。 */
    int returnedToNormalQuantity
) {
    /**
     * @param pool 关联的活动库存池
     * @param stockEntryId 活动库存流水 ID
     */
    public record Transfer(
        /** 变动后的库存池信息。 */
        StockPoolVO pool,
        /** 活动库存变动流水 ID。 */
        long stockEntryId
    ) {
    }
}
