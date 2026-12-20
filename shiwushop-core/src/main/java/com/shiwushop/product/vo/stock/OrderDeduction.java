package com.shiwushop.product.vo.stock;

/** 普通库存扣减。每个 SKU 对应一条已持久化的订单明细。 */
public record OrderDeduction(Long skuId, Long orderItemId, int quantity, int balanceAfter) {}
