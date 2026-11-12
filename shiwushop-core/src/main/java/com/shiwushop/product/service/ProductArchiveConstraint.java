package com.shiwushop.product.service;

/** 供商品归档流程核对尚未完成的营销承诺。 */
public interface ProductArchiveConstraint {
    /** 商品归档调用方已锁店铺及商品；逐项当前读保留活动、参与和退款责任。 */
    boolean hasUnfinishedProductCommitments(Long shopId, Long productId);
}
