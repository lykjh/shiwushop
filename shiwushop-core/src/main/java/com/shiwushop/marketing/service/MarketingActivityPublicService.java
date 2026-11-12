package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.ActivityPublicVO;

/** 查询买家可浏览的营销活动及其商品、优惠内容。 */
public interface MarketingActivityPublicService {
    /** 按活动类型、店铺和 SKU 游标查询公开活动。 */
    ActivityPublicVO.Page list(Long afterId, int size, String type, Long shop, Long sku);

    /** 查询指定公开活动的详情和适用范围。 */
    ActivityPublicVO detail(Long id);
}
