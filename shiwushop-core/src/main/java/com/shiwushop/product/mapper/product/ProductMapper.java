package com.shiwushop.product.mapper.product;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.vo.product.MerchantProductVO;
import com.shiwushop.product.vo.query.product.PublicProductRow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Delete;

import java.math.BigDecimal;
import com.shiwushop.product.vo.stock.ProductSale;
import java.util.List;
import java.util.Collection;

/** 读写商品、品牌关系和销量，并查询公开商品列表。 */
public interface ProductMapper extends BaseMapper<Product> {
    @Select("""
            <script>
            SELECT id, shop_id, category_id, name, status
            FROM products FORCE INDEX (PRIMARY) WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR SHARE
            </script>
            """)
    List<Product> selectCheckoutForShare(@Param("ids") Collection<Long> ids);


    record ListingFacts(boolean unavailableBrand, boolean hasSingleCover, boolean hasValidSku) {}

    @Select("""
            SELECT EXISTS (SELECT 1 FROM product_brands pb
                           LEFT JOIN brands b ON b.id = pb.brand_id AND b.enabled = 1
                           WHERE pb.product_id = #{id} AND b.id IS NULL) AS unavailableBrand,
                   (SELECT COUNT(*) FROM product_images WHERE product_id = #{id} AND is_cover = 1) = 1 AS hasSingleCover,
                   EXISTS (SELECT 1 FROM skus WHERE product_id = #{id} AND status = 'ACTIVE'
                           AND option_signature <> '' AND price > 0 AND stock >= 0) AS hasValidSku
            """)
    ListingFacts listingFacts(@Param("id") Long productId);

    @Select("""
            SELECT p.id, p.shop_id AS shopId, p.category_id AS categoryId, pb.brand_id AS brandId, p.name, p.status
            FROM products p LEFT JOIN product_brands pb ON pb.product_id = p.id
            WHERE p.shop_id = #{shopId}
            ORDER BY p.id DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<MerchantProductVO> selectMerchantPage(@Param("shopId") Long shopId, @Param("offset") long offset,
                                               @Param("limit") int limit);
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

    /** 以共享锁核对商品可售性，允许买家并行读取，阻止下架等并发修改。 */
    @Select("SELECT id, shop_id, category_id, name, description, status, revision, created_at, updated_at FROM products WHERE id = #{id} FOR SHARE")
    Product selectForShare(@Param("id") Long id);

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

    /** 按一批商品 ID 回查当前可见性、价格和展示信息。 */
    List<PublicProductRow> selectPublicCardsByIds(
            @Param("ids") List<Long> ids,
            @Param("categoryId") Long categoryId,
            @Param("brandId") Long brandId,
            @Param("shopId") Long shopId,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice);

    /** 从公开目录按名称检索并按匹配级别和商品 ID 翻页。 */
    List<PublicProductRow> selectDiscoveryCards(@Param("filter") DiscoveryFilter filter,
                                               @Param("ids") List<Long> ids,
                                               @Param("nameOnly") boolean nameOnly,
                                               @Param("afterRank") Integer afterRank,
                                               @Param("afterId") Long afterId,
                                               @Param("limit") int limit);

    List<DiscoverySuggestion> suggestDiscoveryShops(@Param("filter") DiscoveryFilter filter);

    List<DiscoverySuggestion> suggestDiscoveryBrands(@Param("filter") DiscoveryFilter filter);

    record DiscoveryFilter(String keyword, String singleCharacterPattern, Long categoryId, Long brandId,
                           Long shopId, BigDecimal minPrice, BigDecimal maxPrice) {}

    record DiscoverySuggestion(Long id, String name) {}

    /** 读取指定商品的累计销量。 */
    @Select("SELECT COALESCE(sold_count, 0) FROM product_sales_stats WHERE product_id = #{productId}")
    Long getSoldCount(@Param("productId") Long productId);

    /** 按商品主键顺序初始化销量记录或原子累加。 */
    @Insert("""
            <script>
            INSERT INTO product_sales_stats (product_id, sold_count) VALUES
            <foreach collection="sales" item="sale" separator=",">
              (#{sale.productId}, #{sale.quantity})
            </foreach>
            AS sold ON DUPLICATE KEY UPDATE sold_count = product_sales_stats.sold_count + sold.sold_count
            </script>
            """)
    void increaseSoldCounts(@Param("sales") List<ProductSale> sales);
}
