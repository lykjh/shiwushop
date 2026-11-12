package com.shiwushop.member.service;

/** 在积分兑换和退款时记录积分消费、返还及来源批次。 */
public interface MemberPointRedemptionService {
    /** 为指定订单扣减积分并保存批次分摊，按订单键防止重复扣减。 */
    long spend(long userId, long orderId, long units);

    /** 按返还请求键将已消费积分退回原来源，累计返还受原扣减限制。 */
    long returnSpent(long userId, long orderId, Long afterSaleCaseId, long units,
                     String returnKey, boolean platformFailure);
}
