package com.shiwushop.product.vo.query.product;

/** 下单预读只用于确定锁顺序，锁定商品与 SKU 后仍需核对归属。 */
public record CheckoutBinding(Long skuId, Long productId, Long shopId) {}
