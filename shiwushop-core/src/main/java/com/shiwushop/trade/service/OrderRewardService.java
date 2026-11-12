package com.shiwushop.trade.service;

/** 提供订单权益发放与退款冲回的对账入口。 */
public interface OrderRewardService {
    /** 与付款/退款持同一个订单锁；补发和冲回一并提交。 */
    void reconcile(Long orderId, Long taskId, String claimToken);
}
