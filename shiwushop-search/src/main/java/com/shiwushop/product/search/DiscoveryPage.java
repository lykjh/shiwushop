package com.shiwushop.product.search;

import com.shiwushop.product.vo.product.PublicProductVO;

import java.util.List;

/**
 * @param items 本页商品搜索结果
 * @param hasMore 当前结果页之后是否还有记录
 * @param nextCursor 继续读取下一页时使用的游标
 */
public record DiscoveryPage(
    /** 当前对象的明细列表。 */
    List<PublicProductVO> items,
    /** 是否还有下一页。 */
    boolean hasMore,
    /** 下一页查询游标。 */
    String nextCursor
) {
}
