package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.ParticipationPage;
import com.shiwushop.marketing.vo.PointRedemptionPage;

/** 查询买家本人的营销活动参与和积分兑换记录。 */
public interface MarketingParticipationQueryService {
    /** 按类型、状态和游标查询本人参与活动的记录。 */
    ParticipationPage participations(long user, Long afterId, int size, String type, String status);

    /** 按状态和游标查询本人的积分兑换订单记录。 */
    PointRedemptionPage redemptions(long user, Long afterId, int size, String status);
}
