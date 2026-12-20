package com.shiwushop.product.vo.product;

import com.shiwushop.product.vo.query.product.PublicProductRow;

import java.math.BigDecimal;

/**
 * @param id 商品 ID
 * @param name 商品的名称
 * @param coverMediaId 商品封面的媒体 ID
 * @param brand 商品关联的品牌信息
 * @param shop 关联的店铺信息
 * @param startingPrice 该商品用于列表展示的起售价格，单位为元
 * @param soldCount 商品累计成交的件数
 * @param soldOut 该商品是否已经没有可购买库存
 */
public record PublicProductVO(
    /** 当前记录 ID。 */
    Long id,
    /** 名称。 */
    String name,
    /** 商品封面媒体 ID。 */
    Long coverMediaId,
    /** 品牌展示信息。 */
    Brand brand,
    /** 店铺展示信息。 */
    Shop shop,
    /** 商品当前可展示 SKU 的起售价，单位元。 */
    BigDecimal startingPrice,
    /** 已统计的销量件数。 */
    Long soldCount,
    /** 是否无可售库存。 */
    boolean soldOut
) {

    public static PublicProductVO from(PublicProductRow row) {
        return new PublicProductVO(row.getId(), row.getName(), row.getCoverMediaId(),
                row.getBrandId() == null ? null : new Brand(row.getBrandId(), row.getBrandName()),
                new Shop(row.getShopId(), row.getShopName()),
                row.getStartingPrice(), row.getSoldCount(), Boolean.TRUE.equals(row.getSoldOut()));
    }

    /**
     * @param id 品牌 ID
     * @param name 品牌的名称
     */
    public record Brand(
        /** 当前记录 ID。 */
        Long id,
        /** 名称。 */
        String name
    ) {
    }

    /**
     * @param id 店铺 ID
     * @param name 店铺的名称
     */
    public record Shop(
        /** 当前记录 ID。 */
        Long id,
        /** 名称。 */
        String name
    ) {
    }
}
