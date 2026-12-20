package com.shiwushop.aftersale.service.impl;

import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.common.BusinessException;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.aftersale.mapper.AfterSaleCaseMapper;
import lombok.RequiredArgsConstructor;
import com.shiwushop.trade.service.AfterSaleOrderService;
import org.springframework.stereotype.Component;

/** 售后申请与退款共用的归属检查。修改前先锁店铺，再核对订单所属店铺。 */
@Component
@RequiredArgsConstructor
public class AfterSaleAccess {
    private final AfterSaleCaseMapper cases;
    private final MerchantShopAccess merchantAccess;
    private final AccountAccess accountAccess;
    private final AfterSaleOrderService orderAccess;

    /** 读取售后申请，缺失时返回不存在；ID 格式已由入口约束。 */
    public AfterSaleCase requireCase(Long caseId) {
        AfterSaleCase sale = cases.selectById(caseId);
        if (sale == null)
            throw new BusinessException(404, "售后申请不存在");
        return sale;
    }

    /** 校验买家账号及订单归属，防止跨用户查看或修改售后。 */
    public Order buyerOrder(Long buyerId, Long orderId) {
        accountAccess.checkActive(buyerId);
        Order order = orderAccess.find(orderId);
        if (order == null || !buyerId.equals(order.getUserId()))
            throw new BusinessException(404, "订单不存在");
        return order;
    }

    /** 校验店主与订单归属，供只读售后操作使用。 */
    public Order merchantOrder(Long merchantId, Long shopId, Long orderId) {
        return merchantOrder(merchantId, shopId, orderId, false);
    }

    /** 锁定店铺归属后校验订单，供售后状态写入使用。 */
    public Order merchantOrderForUpdate(Long merchantId, Long shopId, Long orderId) {
        return merchantOrder(merchantId, shopId, orderId, true);
    }

    /** 根据是否写入选择店铺归属锁，再确认订单属于该店。 */
    private Order merchantOrder(Long merchantId, Long shopId, Long orderId, boolean lock) {
        if (lock)
            merchantAccess.requireOwnedForUpdate(merchantId, shopId, "店铺不存在");
        else
            merchantAccess.requireOwned(merchantId, shopId, "店铺不存在");
        Order order = orderAccess.find(orderId);
        if (order == null || !shopId.equals(order.getShopId()))
            throw new BusinessException(404, "订单不存在");
        return order;
    }
}
