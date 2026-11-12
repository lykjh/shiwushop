package com.shiwushop.member.service;

import com.shiwushop.member.dto.GrowthAdjustment;
import com.shiwushop.member.vo.GrowthAdjustmentResult;
import com.shiwushop.member.vo.PointAdjustmentResult;
import com.shiwushop.member.dto.PointAdjustment;

/** 处理管理员对成长值和积分的人工调整并保留审计证据。 */
public interface MemberAdministrationService {
    /** 校验调整方向和请求键后写入成长流水并重算等级。 */
    GrowthAdjustmentResult adjustGrowth(Long actorId, Long userId, String requestKey, GrowthAdjustment request);

    /** 校验积分调整及到期时间，记录积分账本和审计。 */
    PointAdjustmentResult adjustPoints(Long actorId, Long userId, String requestKey, PointAdjustment request);
}
