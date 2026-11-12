package com.shiwushop.product.search;

import java.util.List;

/**
 * @param products 商品记录列表
 * @param shops 当前查询涉及的店铺列表
 * @param brands 品牌列表
 */
public record SearchSuggestions(
    /** 商品搜索建议。 */
    List<Entry> products,
    /** 店铺搜索建议。 */
    List<Entry> shops,
    /** 品牌搜索建议。 */
    List<Entry> brands
) {
    /**
     * @param id 商品搜索 ID
     * @param name 商品搜索的名称
     * @param path 文件读取或存放的路径
     */
    public record Entry(
        /** 搜索建议对应的商品、店铺或品牌 ID。 */
        Long id,
        /** 名称。 */
        String name,
        /** 搜索建议对应的跳转路径。 */
        String path
    ) {
    }
}
