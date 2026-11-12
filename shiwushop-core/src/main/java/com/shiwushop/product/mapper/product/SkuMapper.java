package com.shiwushop.product.mapper.product;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.product.entity.product.Sku;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Select;

/** 读写商品 SKU，并提供受库存条件约束的数量更新。 */
public interface SkuMapper extends BaseMapper<Sku> {
    /** 核对指定店铺下活动 SKU 与普通 SKU 是否匹配。 */
    @Select("SELECT a.id FROM marketing_activity_skus a JOIN skus sku ON sku.id=a.sku_id " +
            "JOIN products p ON p.id=sku.product_id WHERE a.id=#{activitySkuId} AND sku.id=#{skuId} AND p.shop_id=#{shopId}")
    Long selectMarketingBinding(@Param("activitySkuId") Long activitySkuId, @Param("skuId") Long skuId,
                                @Param("shopId") Long shopId);
    /** 按 ID 加锁读取 SKU 的价格、状态和库存。 */
    @Select("SELECT id, product_id, option_signature, price, stock, status, created_at, updated_at FROM skus WHERE id = #{skuId} FOR UPDATE")
    Sku selectForUpdate(@Param("skuId") Long skuId);

    /** 仅在扣减数量为正且库存足够时扣减。 */
    @Update("""
            update skus
            set stock = stock - #{quantity}
            where id = #{skuId} and stock >= #{quantity} and #{quantity} > 0
            """)
    int decreaseStock(@Param("skuId") Long skuId, @Param("quantity") int quantity);

    /** 仅接受正数并累加指定 SKU 的库存。 */
    @Update("UPDATE skus SET stock = stock + #{quantity} WHERE id = #{skuId} AND #{quantity} > 0")
    int increaseStock(@Param("skuId") Long skuId, @Param("quantity") int quantity);

    /** 读取指定 SKU 当前可用的库存数量。 */
    @Select("SELECT stock FROM skus WHERE id = #{skuId}")
    Integer selectStock(@Param("skuId") Long skuId);
}
