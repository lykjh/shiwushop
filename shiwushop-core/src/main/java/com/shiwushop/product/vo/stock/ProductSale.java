package com.shiwushop.product.vo.stock;

/** 已成交的商品件数，多个规格按商品汇总。 */
public record ProductSale(long productId, long quantity) {}
