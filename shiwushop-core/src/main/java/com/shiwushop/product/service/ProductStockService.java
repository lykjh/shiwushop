package com.shiwushop.product.service;

import java.util.Collection;
import com.shiwushop.product.vo.stock.MarketingStockMovement;

/** 库存、流水和销量由商品模块维护，加入下单、取消或退款的现有事务。 */
public interface ProductStockService {
    /** 下单时扣减可售库存并记录订单扣减流水，余额不足时拒绝扣减。 */
    void deductForOrder(Long skuId, Long orderItemId, int quantity, int balance, String operationKey);

    /** 取消订单时归还库存并记录取消返还流水。 */
    void returnCancelledOrder(Long skuId, Long orderItemId, int quantity, String operationKey);

    /** 退款时返还应退库存并记录退款返还流水。 */
    void returnRefund(Long skuId, Long orderItemId, int quantity, String operationKey);

    /** 按商品累计本次已成交的数量。 */
    void recordSale(Long productId, int quantity);

    /** 对去重后的商品 ID 写入搜索刷新事件。 */
    void refreshProducts(Collection<Long> productIds);

    /** 已持有事务与店铺先序锁的活动编排调用；负数划出、正数划回。 */
    MarketingStockMovement moveNormalForMarketing(Long actorUserId, Long skuId, Long activitySkuId,
                                                   int normalDelta, String operationKey, String operationReason);
}
