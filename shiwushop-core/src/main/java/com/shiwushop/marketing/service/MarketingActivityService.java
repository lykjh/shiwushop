package com.shiwushop.marketing.service;

import com.shiwushop.marketing.dto.*;
import com.shiwushop.marketing.vo.ActivityAdminVO;
import com.shiwushop.marketing.vo.BudgetVO;

/** 管理营销活动草稿、审批、商家协议和启停状态。 */
public interface MarketingActivityService {
    /** 按权限和筛选条件游标查询活动。 */
    ActivityAdminVO.Page list(Long actor, Long shop, Long afterId, int size, String type, String status, String code);

    /** 按操作者和店铺权限读取活动详情。 */
    ActivityAdminVO.Version detail(Long actor, Long shop, Long id);

    /** 按请求键创建或重放活动草稿。 */
    ActivityAdminVO.Version create(Long actor, Long shop, String key, ActivityDraft draft);

    /** 校验并更新可编辑草稿的活动规则与资源。 */
    ActivityAdminVO.Version edit(Long actor, Long shop, Long id, String etag, ActivityDraft draft);

    /** 提交指定活动版本供平台审核。 */
    ActivityAdminVO.Version submit(Long actor, Long shop, Long id, String etag);

    /** 审核提交的活动，批准前复核适用商品和预算条件。 */
    ActivityAdminVO.Version decide(Long actor, Long id, String etag, ActivityDecision decision);

    /** 记录店主对指定活动预算协议的同意。 */
    BudgetVO agree(Long actor, Long shop, Long id, String etag, ActivityAgreement agreement);

    /** 以既有活动为来源建立待提交的新修订。 */
    ActivityAdminVO.Version revise(Long actor, Long shop, Long id, String key, ActivityReason reason);

    /** 由平台暂停、恢复或终止活动。 */
    ActivityAdminVO.Version transition(Long actor, Long id, String etag, String command, ActivityReason reason);

    /** 列出到达状态切换时间的活动 ID。 */
    java.util.List<Long> due();

    /** 复核活动时间和当前状态，推进到运行或结束。 */
    void advance(Long id);
}
