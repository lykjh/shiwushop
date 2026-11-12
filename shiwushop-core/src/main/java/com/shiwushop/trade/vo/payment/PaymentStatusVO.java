package com.shiwushop.trade.vo.payment;

import java.time.LocalDateTime;

/**
 * @param orderId 订单 ID
 * @param orderStatus 订单当前的支付或取消状态
 * @param payExpiresAt 订单允许完成付款的截止时间
 * @param payment 关联的支付记录
 */
public record PaymentStatusVO(
    /** 关联订单 ID。 */
    Long orderId,
    /** 订单支付状态。 */
    String orderStatus,
    /** 订单付款截止时间。 */
    LocalDateTime payExpiresAt,
    /** 订单的支付尝试信息。 */
    Payment payment
) {
    /**
     * @param id 支付交易 ID
     * @param channel 支付或发起业务所用的渠道代码
     * @param status 支付交易当前的状态
     * @param paidAt 实际支付发生的时间
     */
    public record Payment(
        /** 当前记录 ID。 */
        Long id,
        /** 支付渠道。 */
        String channel,
        /** 支付尝试状态，取值见 PaymentAttemptStatus。 */
        String status,
        /** 支付或结算完成时间。 */
        LocalDateTime paidAt
    ) {
    }
}
