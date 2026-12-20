package com.shiwushop.trade.mapper.cart;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.trade.entity.cart.CartItem;
import org.apache.ibatis.annotations.Param;
import java.util.List;

/** 读写买家购物车项目，并按用户归属锁定待修改的记录。 */
public interface CartItemMapper extends BaseMapper<CartItem> {
    /** 按用户和购物车项 ID 加锁读取本人项目。 */
    CartItem selectOwnedForUpdate(@Param("userId") Long userId, @Param("id") Long id);

    List<CartItem> selectOwned(@Param("userId") Long userId, @Param("ids") List<Long> ids);

    int deleteOwned(@Param("userId") Long userId, @Param("ids") List<Long> ids);

    List<CartItem> lockOwned(@Param("userId") Long userId, @Param("ids") List<Long> ids);

    /** 新建用户与 SKU 的购物车项，已存在时累加数量。 */
    int insertOrUpdateCartItem(@Param("userId") Long userId, @Param("skuId") Long skuId, @Param("quantity") Integer quantity);
}
