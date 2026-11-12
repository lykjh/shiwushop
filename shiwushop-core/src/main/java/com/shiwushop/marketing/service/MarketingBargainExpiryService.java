package com.shiwushop.marketing.service;

import java.util.List;

/** 查找并关闭到期砍价单，释放对应参与和名额。 */
public interface MarketingBargainExpiryService {
    /** 列出已到助力或下单期限的砍价单 ID。 */
    List<Long> due();

    /** 锁定砍价单并复核到期状态，结束后释放仍占用的资源。 */
    void expire(long bargainId);
}
