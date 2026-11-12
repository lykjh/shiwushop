package com.shiwushop.product.vo.stock;

/** 普通库存侧一次划拨的原始流水事实；重放返回首次的余额。
 * @param movementId 库存变动流水 ID
 * @param normalBalanceAfter 划转后的普通库存余额
 * @param normalDelta 本次划转使普通库存变化的件数
 * @param replayed 本次响应是否来自已处理请求的重放
 */
public record MarketingStockMovement(
    /** 普通库存变动流水 ID。 */
    Long movementId,
    /** 本次变动后的普通库存件数。 */
    int normalBalanceAfter,
    /** 普通库存本次增减件数。 */
    int normalDelta,
    /** 是否为幂等重放；重放返回原流水结果。 */
    boolean replayed
) {
}
