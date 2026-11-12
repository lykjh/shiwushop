package com.shiwushop.merchant.mapper.shop;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.merchant.entity.shop.ShopReturnProfile;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 保存店铺退货收件与联系方式的加密资料。 */
public interface ShopReturnProfileMapper extends BaseMapper<ShopReturnProfile> {
    /** 按店铺 ID 加锁读取退货资料。 */
    @Select("SELECT * FROM shop_return_profiles WHERE shop_id = #{shopId} FOR UPDATE")
    ShopReturnProfile selectForUpdate(@Param("shopId") Long shopId);
}
