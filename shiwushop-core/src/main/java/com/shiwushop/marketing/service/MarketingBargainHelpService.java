package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.BargainHelpVO;

/** 处理已登录用户对砍价单的助力。 */
public interface MarketingBargainHelpService {
    /** 在砍价单锁内校验助力资格、额度和请求键，记录本次砍价进度。 */
    BargainHelpVO help(Long helperUserId, long bargainId, String requestKey);
}
