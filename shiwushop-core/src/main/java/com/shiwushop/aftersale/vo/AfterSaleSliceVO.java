package com.shiwushop.aftersale.vo;

import java.util.List;

/**
 * @param items 当前返回的明细列表
 * @param nextBeforeId 请求更早一页时携带的 ID 游标
 */
public record AfterSaleSliceVO(
    /** 当前对象的明细列表。 */
    List<AfterSaleVO> items,
    /** 下一页的向前 ID 游标。 */
    Long nextBeforeId
) {
}
