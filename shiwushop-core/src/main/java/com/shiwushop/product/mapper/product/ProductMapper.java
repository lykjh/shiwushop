package com.shiwushop.product.mapper.product;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.vo.query.product.PublicProductRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Delete;

import java.math.BigDecimal;
import java.util.List;

/** 读写商品、品牌关系和销量，并查询公开商品列表。 */
public interface ProductMapper extends BaseMapper<Product> {
    /** 建立商品与指定品牌的关联。 */
    @Insert("INSERT INTO product_brands(product_id, brand_id) VALUES (#{productId}, #{brandId})")
    int insertBrand(@Param("productId") Long productId, @Param("brandId") Long brandId);

    /** 移除指定商品现有的品牌关联。 */
    @Delete("DELETE FROM product_brands WHERE product_id = #{productId}")
    int deleteBrand(@Param("productId") Long productId);

    /** 读取指定商品关联的品牌 ID。 */
    @Select("SELECT brand_id FROM product_brands WHERE product_id = #{productId}")
    Long selectBrandId(@Param("productId") Long productId);

    /** 按 ID 加锁读取商品状态和资料修订号。 */
    @Select("SELECT id, shop_id, category_id, name, description, status, revision, created_at, updated_at FROM products WHERE id = #{id} FOR UPDATE")
    Product selectForUpdate(@Param("id") Long id);

    /** 查找该商品是否还关联待付款订单项。 */
    @Select("""
            SELECT item.id FROM order_items item
            JOIN skus sku ON sku.id = item.sku_id
            JOIN orders ord ON ord.id = item.order_id
            WHERE sku.product_id = #{productId} AND ord.status = 'UNPAID'
            LIMIT 1
            """)
    Long selectUnpaidOrderItem(@Param("productId") Long productId);

    /** 按商品主键倒序查询公开商品并按 ID 游标翻页。 */
    List<PublicProductRow> selectPublicPage(
            @Param("categoryId") Long categoryId,
            @Param("brandId") Long brandId,
            @Param("shopId") Long shopId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("afterId") Long afterId,
            @Param("limit") int limit);

    /** 按店铺商品索引查询指定店铺的上架商品。 */
    List<PublicProductRow> selectPublicShopPage(
            @Param("categoryId") Long categoryId,
            @Param("brandId") Long brandId,
            @Param("shopId") Long shopId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("afterId") Long afterId,
            @Param("limit") int limit);

    /** 按分类、品牌、店铺及价格条件查询公开商品。 */
    List<PublicProductRow> selectPublicFilteredPage(
            @Param("categoryId") Long categoryId,
            @Param("brandId") Long brandId,
            @Param("shopId") Long shopId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("afterId") Long afterId,
            @Param("limit") int limit);

    /** 先按品牌关联缩小范围，再按商品 ID 游标查询。 */
    List<PublicProductRow> selectPublicBrandPage(
            @Param("categoryId") Long categoryId,
            @Param("brandId") Long brandId,
            @Param("shopId") Long shopId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("afterId") Long afterId,
            @Param("limit") int limit);

    /** 按一批商品 ID 回查当前可见性、价格和展示信息。 */
    List<PublicProductRow> selectPublicCardsByIds(
            @Param("ids") List<Long> ids,
            @Param("categoryId") Long categoryId,
            @Param("brandId") Long brandId,
            @Param("shopId") Long shopId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice);

    /** 读取指定商品的累计销量。 */
    @Select("SELECT COALESCE(sold_count, 0) FROM product_sales_stats WHERE product_id = #{productId}")
    Long getSoldCount(@Param("productId") Long productId);

    /** 初始化销量记录或原子累加指定数量。 */
    @Insert("""
            INSERT INTO product_sales_stats (product_id, sold_count) VALUES (#{productId}, #{quantity})
            ON DUPLICATE KEY UPDATE sold_count = sold_count + VALUES(sold_count)
            """)
    int increaseSoldCount(@Param("productId") Long productId, @Param("quantity") int quantity);
}
