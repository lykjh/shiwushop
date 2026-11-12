package com.shiwushop.payment.vo;

import com.shiwushop.payment.entity.ReconciliationIssue;

import java.util.List;

/**
 * @param items 当前返回的明细列表
 * @param hasMore 当前结果页之后是否还有记录
 * @param nextCursor 继续读取下一页时使用的游标
 */
public record ReconciliationIssuePage(
    /** 当前对象的明细列表。 */
    List<ReconciliationIssue> items,
    /** 是否还有下一页。 */
    boolean hasMore,
    /** 下一页查询游标。 */
    Long nextCursor
) {
}
