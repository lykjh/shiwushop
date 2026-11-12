package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.BargainPublicVO;

/** 查询砍价单的公开信息及本人参与记录。 */
public interface MarketingBargainQueryService {
    /** 查询指定砍价单的公开详情。 */
    BargainPublicVO detail(long bargainId);

    /** 按本人身份读取指定砍价单详情。 */
    BargainPublicVO.Mine mineDetail(long user, long bargainId);

    /** 按状态和游标查询本人发起的砍价单。 */
    BargainPublicVO.Page mine(long user, Long afterId, int size, String status);
}
