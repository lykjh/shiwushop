package com.shiwushop.product.vo.inventory;

import java.time.LocalDateTime;

/**
 * @param id 库存流水 ID
 * @param reason 库存流水此次处理或状态变化的原因
 * @param delta 本次记录的变化量，可为正或负
 * @param balanceAfter 本次操作后的余额
 * @param orderItemId 订单明细项 ID
 * @param createdAt 记录的创建时间
 */
public record InventoryMovementVO(
    /** 当前记录 ID。 */
    Long id,
    /** 库存变动原因代码。 */
    String reason,
    /** 本次库存增减件数，正数增加、负数减少。 */
    int delta,
    /** 本次变动后的余额。 */
    int balanceAfter,
    /** 关联订单明细 ID。 */
    Long orderItemId,
    /** 记录创建时间。 */
    LocalDateTime createdAt
) {
}
