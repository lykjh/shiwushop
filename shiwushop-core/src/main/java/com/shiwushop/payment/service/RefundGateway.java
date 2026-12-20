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

    enum Outcome { SUCCESS, UNKNOWN, FAILED }

    record Result(Outcome outcome, String outTradeNo, String tradeNo,
                  String outRequestNo, BigDecimal amount) {
        public Result(boolean succeeded, String outTradeNo, String tradeNo, String outRequestNo, BigDecimal amount) {
            this(succeeded ? Outcome.SUCCESS : Outcome.UNKNOWN, outTradeNo, tradeNo, outRequestNo, amount);
        }

        public boolean succeeded() {
            return outcome == Outcome.SUCCESS;
        }
    }
}
