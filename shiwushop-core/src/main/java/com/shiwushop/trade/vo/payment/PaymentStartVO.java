package com.shiwushop.trade.vo.payment;

/**
 * @param paymentId 支付记录 ID
 * @param orderId 订单 ID
 * @param channel 支付或发起业务所用的渠道代码
 * @param status 支付交易当前的状态
 * @param payUrl 前往收银台或支付页面的地址
 */
public record PaymentStartVO(
    /** 支付记录 ID。 */
    Long paymentId,
    /** 关联订单 ID。 */
    Long orderId,
    /** 支付渠道。 */
    String channel,
    /** 支付尝试状态，取值见 PaymentAttemptStatus。 */
    String status,
    /** 支付跳转地址。 */
    String payUrl
) {
}
