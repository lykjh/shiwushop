package com.shiwushop.trade.service;

import com.shiwushop.trade.dto.cart.QuoteRequest;
import com.shiwushop.marketing.vo.QuoteVO;

/** 提供订单提交前的金额、优惠及可用性预览。 */
public interface CheckoutQuoteService {
    /** 报价只预览、不占资源；提交订单仍需在锁内复算并核对报价哈希。 */
    QuoteVO quote(Long user, QuoteRequest request);
}
