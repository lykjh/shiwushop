package com.shiwushop.product.vo.stock;

/** 每条返还流水保留来源明细和业务操作键。 */
public record ReturnLine(long skuId, long orderItemId, int quantity, String operationKey) {}
