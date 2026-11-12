package com.shiwushop.aftersale.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @param currentStatus 记录当前的业务状态
 * @param items 当前返回的明细列表
 * @param nextBeforeId 请求更早一页时携带的 ID 游标
 */
public record AfterSaleTimelineVO(
    /** 当前售后单状态。 */
    String currentStatus,
    /** 当前对象的明细列表。 */
    List<Event> items,
    /** 下一页的向前 ID 游标。 */
    Long nextBeforeId
) {
    /**
     * @param id 售后申请 ID
     * @param action 执行的业务动作代码
     * @param summary 供列表展示或审计核对的摘要信息
     * @param occurredAt 业务事件实际发生的时间
     */
    public record Event(
        /** 当前记录 ID。 */
        Long id,
        /** 审计操作代码。 */
        String action,
        /** 审计或差异摘要。 */
        String summary,
        /** 审计事件发生时间。 */
        LocalDateTime occurredAt
    ) {
    }
}
