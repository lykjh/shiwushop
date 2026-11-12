package com.shiwushop.trade.service;

import com.shiwushop.trade.dto.cart.CartAddDTO;
import com.shiwushop.trade.vo.cart.CartItemVO;

import java.util.List;

/** 维护买家本人的购物车项目与数量。 */
public interface CartService {
    /** 校验 SKU 可售性和累计购买数量后添加到购物车；同一 SKU 已存在时累加数量。 */
    CartItemVO add(Long userId, CartAddDTO dto);

    /** 查询当前用户购物车中的项目及最新商品信息。 */
    List<CartItemVO> list(Long userId);

    /** 修改本人购物车项目的购买数量。 */
    CartItemVO updateQuantity(Long userId, Long id, Integer quantity);

    /** 删除本人购物车项目。 */
    void delete(Long userId, Long id);
}
