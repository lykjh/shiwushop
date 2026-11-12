package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.GroupPublicVO;

/** 查询买家可加入的拼团及公开团单详情。 */
public interface MarketingGroupPublicService {
    /** 按活动和活动 SKU 游标查询仍可加入的团单。 */
    GroupPublicVO.Page available(long activityId, long activitySkuId, Long afterId, int size);

    /** 查询指定团单的公开进度和详情。 */
    GroupPublicVO detail(long groupId);
}
