package com.shiwushop.marketing.service;

import com.shiwushop.marketing.vo.MarketingOrderSource;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 由持有订单锁的调用方在同一事务内调用；状态去重归订单／售后层，不能直接重放结算。 */
public interface MarketingOrderSettlement {
    /** 校验活动下单来源并准备参与记录、团单或砍价关联，供订单结算使用。 */
    MarketingOrderSource prepareSource(Long userId, String businessType, Long activitySkuId,
                                       int quantity, Long groupId, Long bargainId, String requestKey);

    /** 在订单锁之前先锁团/砍价根，再锁参与根；普通订单返回 null。 */
    MarketingOrderSource lockSource(Long orderId);

    /** 按订单读取已保存的活动参与关系。 */
    OrderParticipation orderParticipation(long orderId);

    record OrderParticipation(Long groupId, long participationId, Long bargainId) {}

    record Reservation(long order, long shop, long user, LocalDateTime deadline) {}

    /** 活动参与只绑定单个订单明细，不接受普通优惠或用券。 */
    void reserveActivity(Reservation reservation, long itemId, long participationId);

    /** items 映射 SKU 与已创建的订单明细，discounts 必须来自服务端重新确认的报价。 */
    void reserveDiscounts(Reservation reservation, Long coupon, Map<Long, Long> items,
                          List<MarketingPricingService.Allocation> discounts);

    void confirmPaid(long order, long user);

    /** 释放未付款的预占，已付订单撤销走 refund。 */
    void releaseUnpaid(long order, long user);

    /** sale 是已确认退款的售后单 ID，分摊只读取原订单快照。 */
    void refund(long order, long sale);
}
