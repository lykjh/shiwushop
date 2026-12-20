package com.shiwushop.trade.service;

import java.math.BigDecimal;

/** 模拟渠道只读取原支付下可恢复的退款金额，未登记或已失败时返回 null。 */
public interface RefundRequestLookup {
    BigDecimal recoverableAmount(Long paymentAttemptId, String outRequestNo);
}
