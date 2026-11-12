package com.shiwushop.aftersale.vo.timeout;

import com.shiwushop.aftersale.entity.timeout.AfterSaleTimeoutTask;

import java.util.List;

/**
 * @param items 当前返回的明细列表
 * @param hasMore 当前结果页之后是否还有记录
 * @param nextBeforeId 请求更早一页时携带的 ID 游标
 */
public record AfterSaleTimeoutPageVO(
    /** 当前对象的明细列表。 */
    List<AfterSaleTimeoutTask> items,
    /** 是否还有下一页。 */
    boolean hasMore,
    /** 下一页的向前 ID 游标。 */
    Long nextBeforeId
) {
}
