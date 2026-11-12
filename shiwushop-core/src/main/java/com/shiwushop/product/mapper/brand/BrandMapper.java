package com.shiwushop.product.mapper.brand;

import com.shiwushop.product.vo.brand.BrandPublicVO;
import com.shiwushop.product.vo.brand.AdminBrandListVO;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.product.entity.brand.Brand;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 读写商品品牌，并按商品分类提供公开品牌列表。 */
public interface BrandMapper extends BaseMapper<Brand> {
    /** 按 ID 顺序读取后台品牌管理所需字段。 */
    @Select("SELECT id, name, logo_media_id AS logoMediaId, enabled FROM brands ORDER BY id")
    List<AdminBrandListVO> selectAdminList();

    /** 按可见商品分类筛选关联的公开品牌。 */
    List<BrandPublicVO> selectPublicByCategory(@Param("categoryId") Long categoryId);
}
