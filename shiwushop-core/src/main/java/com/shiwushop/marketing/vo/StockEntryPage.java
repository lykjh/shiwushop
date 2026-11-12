package com.shiwushop.marketing.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * @param items 当前返回的明细列表
 * @param hasMore 当前结果页之后是否还有记录
 * @param nextAfterId 请求下一页时携带的 ID 游标
 */
public record StockEntryPage(
    /** 当前对象的明细列表。 */
    List<StockEntry> items,
    /** 是否还有下一页。 */
    boolean hasMore,
    /** 下一页的起始 ID 游标。 */
    Long nextAfterId
) {
    /**
     * @param id 库存流水 ID
     * @param reason 库存流水此次处理或状态变化的原因
     * @param allocatedDelta 活动库存已划拨数量的变化量
     * @param availableDelta 可用余额或数量的变化量
     * @param heldDelta 本次操作导致的占用余额变化量
     * @param consumedDelta 消耗数量在本次操作中的变化量
     * @param returnedDelta 退回数量在本次操作中的变化量
     * @param orderItemId 订单明细项 ID
     * @param participationId 营销活动参与记录 ID
     * @param createdAt 记录的创建时间
     */
    public record StockEntry(
        /** 当前记录 ID。 */
        long id,
        /** 活动库存流水的变动原因代码。 */
        String reason,
        /** 本次累计划入库存的增减件数。 */
        int allocatedDelta,
        /** 本次可用余额变化量。 */
        int availableDelta,
        /** 本次占用余额变化量。 */
        int heldDelta,
        /** 本次已消耗库存变化件数。 */
        int consumedDelta,
        /** 本次退回普通库存变化件数。 */
        int returnedDelta,
        /** 关联订单明细 ID。 */
        Long orderItemId,
        /** 活动参与资格记录 ID。 */
        Long participationId,
        /** 记录创建时间。 */
        OffsetDateTime createdAt
    ) {
    }
}
