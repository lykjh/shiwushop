package com.shiwushop.product.service;

import java.math.BigDecimal;

/** 商品变价事务持有SKU锁后，同步核对已存在的价格承诺。 */
public interface SkuPriceConstraint {
    /** 复核拟修改的 SKU 普通价，低于有效会员价承诺时拒绝修改。 */
    void check(Long skuId, BigDecimal newPrice);
}
