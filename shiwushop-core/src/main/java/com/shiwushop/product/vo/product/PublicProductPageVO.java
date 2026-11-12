package com.shiwushop.product.vo.product;

import java.util.List;

/**
 * @param items 本页公开商品及其展示信息
 * @param size 本次请求指定的分页大小
 * @param hasMore 当前结果页之后是否还有记录
 * @param nextCursor 继续读取下一页时使用的游标
 */
public record PublicProductPageVO(
    /** 当前对象的明细列表。 */
    List<PublicProductVO> items,
    /** 每页请求条数。 */
    int size,
    /** 是否还有下一页。 */
    boolean hasMore,
    /** 下一页查询游标。 */
    Long nextCursor
) {
}
