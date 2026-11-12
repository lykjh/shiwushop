package com.shiwushop.product.mapper.product;

import com.shiwushop.product.entity.product.ProductDisplayAttribute;
import org.apache.ibatis.annotations.*;

import java.util.List;

/** 保存商品详情页展示的参数名称、取值和顺序。 */
public interface ProductDisplayAttributeMapper {
    /** 按展示位置和参数名称列出商品参数。 */
    @Select("SELECT product_id, attribute_key, attribute_value, position FROM product_display_attributes WHERE product_id=#{productId} ORDER BY position, attribute_key")
    List<ProductDisplayAttribute> list(@Param("productId") Long productId);

    /** 删除指定商品原有的展示参数。 */
    @Delete("DELETE FROM product_display_attributes WHERE product_id=#{productId}")
    int delete(@Param("productId") Long productId);

    /** 保存一项商品展示参数及其展示位置。 */
    @Insert("INSERT INTO product_display_attributes(product_id,attribute_key,attribute_value,position) VALUES(#{productId},#{attributeKey},#{attributeValue},#{position})")
    int insert(ProductDisplayAttribute attribute);
}
