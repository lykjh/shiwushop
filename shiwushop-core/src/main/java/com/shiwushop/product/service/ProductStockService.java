package com.shiwushop.product.service;

import com.shiwushop.product.vo.stock.OrderDeduction;
import com.shiwushop.product.vo.stock.ReturnLine;
import com.shiwushop.product.vo.stock.ProductSale;
import com.shiwushop.product.vo.stock.MarketingStockMovement;

import java.util.List;

/** 库存、流水和销量由商品模块维护，加入下单、取消或退款的现有事务。 */
public interface ProductStockService {
    /** 下单时扣减可售库存并记录订单扣减流水，余额不足时拒绝扣减。 */
    void deductForOrder(Long orderId, List<OrderDeduction> lines);

    void returnCancelledOrder(List<ReturnLine> lines);

    void returnRefund(List<ReturnLine> lines);

    /** 按商品累计本次已成交的数量。 */
    void recordSales(List<ProductSale> sales);

    /** 已持有事务与店铺先序锁的活动编排调用；负数划出、正数划回。 */
    MarketingStockMovement moveNormalForMarketing(Long actorUserId, Long skuId, Long activitySkuId,
                                                   int normalDelta, String operationKey, String operationReason);
}
