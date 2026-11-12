package com.shiwushop.payment.service;

import java.math.BigDecimal;

/** 封装按原支付交易发起退款及核对退款结果的渠道能力。 */
public interface RefundGateway {
    /** 判断退款渠道是否具备所需商户配置。 */
    boolean configured();

    /** 用固定退款请求号发起退款，供失败重试时保持幂等。 */
    Result refund(String outTradeNo, String tradeNo, String outRequestNo, BigDecimal amount);

    /** 按原交易及退款请求号核对渠道退款结果。 */
    Result query(String outTradeNo, String tradeNo, String outRequestNo);

    /**
     * @param succeeded 本次操作或拼团是否成功
     * @param outTradeNo 提交给支付渠道的商户订单号
     * @param tradeNo 支付渠道返回的交易流水号
     * @param outRequestNo 提交给支付渠道的商户退款请求号
     * @param amount 本次操作涉及的金额，单位为元
     */
    record Result(boolean succeeded, String outTradeNo, String tradeNo,
                  String outRequestNo, BigDecimal amount) {
    }
}
