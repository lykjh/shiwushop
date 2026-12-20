package com.shiwushop.product.mapper.product;

import com.shiwushop.product.vo.stock.OrderDeduction;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.product.entity.product.Sku;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Select;
import com.shiwushop.product.vo.query.product.CheckoutBinding;
import java.util.Collection;
import java.util.List;

/** 读写商品 SKU，并提供受库存条件约束的数量更新。 */
public interface SkuMapper extends BaseMapper<Sku> {
    @Select("""
            <script>
            SELECT id, product_id, price, stock, status
            FROM skus FORCE INDEX (PRIMARY) WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR UPDATE
            </script>
            """)
    List<Sku> selectForUpdateByIds(@Param("ids") Collection<Long> ids);

    @Select("""
            <script>
            SELECT s.id AS skuId, s.product_id AS productId, p.shop_id AS shopId
            FROM skus s JOIN products p ON p.id=s.product_id WHERE s.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    List<CheckoutBinding> selectCheckoutBindings(@Param("ids") Collection<Long> ids);

    /** 核对指定店铺下活动 SKU 与普通 SKU 是否匹配。 */
    @Select("SELECT a.id FROM marketing_activity_skus a JOIN skus sku ON sku.id=a.sku_id " +
            "JOIN products p ON p.id=sku.product_id WHERE a.id=#{activitySkuId} AND sku.id=#{skuId} AND p.shop_id=#{shopId}")
    Long selectMarketingBinding(@Param("activitySkuId") Long activitySkuId, @Param("skuId") Long skuId,
                                @Param("shopId") Long shopId);
    /** 按 ID 加锁读取 SKU 的价格、状态和库存。 */
    @Select("SELECT id, product_id, option_signature, price, stock, status, created_at, updated_at FROM skus WHERE id = #{skuId} FOR UPDATE")
    Sku selectForUpdate(@Param("skuId") Long skuId);

    /** 以共享锁核对价格和状态；不用于扣减普通库存。 */
    @Select("SELECT id, product_id, option_signature, price, stock, status, created_at, updated_at FROM skus WHERE id = #{skuId} FOR SHARE")
    Sku selectForShare(@Param("skuId") Long skuId);

    /** 下单已按主键加锁，逐行校验扣量和余额，部分成功也须由调用方回滚。 */
    @Update("""
            <script>
            UPDATE skus s JOIN (
              <foreach collection="lines" item="line" separator=" UNION ALL ">
                SELECT #{line.skuId} AS sku_id, #{line.quantity} AS qty, #{line.balanceAfter} AS balance
              </foreach>
            ) d ON s.id=d.sku_id
            SET s.stock=s.stock-d.qty
            WHERE d.qty > 0 AND s.stock >= d.qty AND s.stock-d.qty=d.balance
            </script>
            """)
    int deductForOrder(@Param("lines") List<OrderDeduction> lines);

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

    /** 调用方已按主键锁住全部 SKU，每个 SKU 仅更新一次。 */
    @Update("""
            <script>
            UPDATE skus s JOIN (
              <foreach collection="skus" item="sku" separator=" UNION ALL ">
                SELECT #{sku.id} AS sku_id, #{sku.stock} AS balance
              </foreach>
            ) r ON r.sku_id=s.id
            SET s.stock=r.balance WHERE r.balance > s.stock
            </script>
            """)
    int restoreStock(@Param("skus") List<Sku> skus);
}
