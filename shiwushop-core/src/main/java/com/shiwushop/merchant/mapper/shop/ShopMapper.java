package com.shiwushop.merchant.mapper.shop;

import com.shiwushop.merchant.vo.shop.ShopCategoryVO;
import com.shiwushop.merchant.vo.shop.ShopPublicVO;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.merchant.entity.shop.Shop;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.time.LocalDate;
import java.util.Collection;

/** 读写店铺资料、资质状态及公开店铺列表。 */
public interface ShopMapper extends BaseMapper<Shop> {
    @Select("""
            <script>
            SELECT id, owner_user_id, enabled, qualification_valid_until, qualification_revoked
            FROM shops FORCE INDEX (PRIMARY) WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR UPDATE
            </script>
            """)
    List<Shop> lockByIds(@Param("ids") Collection<Long> ids);

    /** 按店铺 ID 加锁读取店铺记录。 */
    @Select("SELECT * FROM shops WHERE id = #{shopId} FOR UPDATE")
    Shop selectForUpdate(@Param("shopId") Long shopId);

    @Select("SELECT * FROM shops WHERE id = #{shopId} FOR SHARE")
    Shop selectForShare(@Param("shopId") Long shopId);

    /** 查找当前启用但资质有效期已过的店铺 ID。 */
    @Select("SELECT id FROM shops WHERE enabled=1 AND qualification_valid_until < #{today} " +
            "ORDER BY qualification_valid_until,id LIMIT 1000")
    List<Long> selectExpiredQualificationIds(@Param("today") LocalDate today);

    /** 取得行锁后以当前资质为准，续期或其他节点已处理时不再停业。 */
    @Update("""
            UPDATE shops SET enabled=0
            WHERE id=#{shopId} AND enabled=1
              AND (qualification_revoked=1 OR qualification_valid_until < #{today})
            """)
    int closeIfExpired(@Param("shopId") Long shopId, @Param("today") LocalDate today);

    /** 分页读取仍有效且在指定可见分类范围有上架商品的店铺。 */
    List<ShopPublicVO> selectPublicPage(@Param("categoryId") Long categoryId,
                                        @Param("size") int size,
                                        @Param("offset") long offset);

    /** 统计在相同公开分类筛选范围内的店铺数。 */
    long countPublic(@Param("categoryId") Long categoryId);

    /** 列出指定店铺存在上架商品的公开分类。 */
    List<ShopCategoryVO> selectPublicCategories(@Param("shopId") Long shopId);
}
