package com.shiwushop.marketing.service;

import java.util.List;

/** 推进到期未成团的拼团，并关闭其成团履约资格。 */
public interface MarketingGroupExpiryService {
    /** 列出到期且仍在拼团中的团单 ID。 */
    List<Long> due();

    /** 按店铺和团单锁序复核到期条件，将仍未成团的团单标记失败。 */
    void expire(long groupId);
}
