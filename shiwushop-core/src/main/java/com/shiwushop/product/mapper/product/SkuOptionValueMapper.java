package com.shiwushop.product.mapper.product;

import com.shiwushop.product.vo.query.product.SkuOptionValueRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 保存 SKU 与商品规格选项值之间的关联。 */
public interface SkuOptionValueMapper {
    /** 关联指定 SKU 和一个规格选项值。 */
    @Insert("INSERT INTO sku_option_values (sku_id, option_value_id) VALUES (#{skuId}, #{valueId})")
    int insertLink(@Param("skuId") Long skuId, @Param("valueId") Long valueId);

    /** 读取指定 SKU 对应的规格选项值 ID。 */
    List<Long> selectValueIds(@Param("skuId") Long skuId);

    /** 批量查询一组 SKU 的规格关联。 */
    List<SkuOptionValueRow> selectSkuValues(@Param("skuIds") List<Long> skuIds);
}
