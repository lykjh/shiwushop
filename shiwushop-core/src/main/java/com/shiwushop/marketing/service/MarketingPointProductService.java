package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.PointProductPage;

/** 提供买家当前可用积分兑换的商品列表。 */
public interface MarketingPointProductService {
    /** 按店铺和游标查询当前处于可兑换状态的商品。 */
    PointProductPage available(Long shopId, Long afterId, int size);
}
