package com.shiwushop.marketing.service;

import com.shiwushop.marketing.dto.BudgetAdjustment;
import com.shiwushop.marketing.vo.*;

import java.util.List;

/** shopId为空表示管理员入口，否则始终核对当前店主；只调整额度，不代表商家同意协议。 */
public interface MarketingBudgetService {
    /** 按平台或店铺权限查询活动预算。 */
    List<BudgetVO> list(Long actorId, Long shopId, Long activityId);

    /** 按预算 ID 和游标查询预算流水。 */
    BudgetEntryPage entries(Long actorId, Long shopId, Long budgetId, Long afterId, int size);

    /** 校验预算调整及请求键后写入额度和流水。 */
    BudgetAdjustmentResult adjust(Long actorId, Long shopId, Long budgetId, String requestKey,
                                  BudgetAdjustment request);
}
