package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.BargainPublicVO;

/** 为买家发起砍价活动并登记参与记录。 */
public interface MarketingBargainStartService {
    /** 复核可交易状态、活动 SKU 和发起额度，按请求键发起砍价单。 */
    BargainPublicVO.Mine start(Long user, long activitySkuId, String requestKey);
}
