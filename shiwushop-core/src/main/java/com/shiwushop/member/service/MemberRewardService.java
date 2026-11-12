package com.shiwushop.member.service;

import com.shiwushop.member.dto.RewardLine;

import java.time.LocalDateTime;
import java.util.List;

/** 所有权益写入加入调用方事务；调用方先持有订单锁，会员实现再锁账户。 */
public interface MemberRewardService {
    /** 新结算在 SKU 锁之前取得会员账户锁，随后 orderCreated 复用当前事务。 */
    String prepareOrder(Long userId);

    /** 按订单项登记积分和成长任务，并根据下单时店主快照排除自店购买。 */
    void orderCreated(Long userId, Long ownerAtOrder, LocalDateTime createdAt, List<RewardLine> lines);

    /** 付款确认后处理订单项的消费积分。 */
    void paymentConfirmed(Long userId, Long orderId, LocalDateTime paidAt, List<RewardLine> lines);

    /** 确认收货后推进该订单的成长任务。 */
    void receiptConfirmed(Long orderId, LocalDateTime confirmedAt);

    /** 到达成长入账时间后复核售后条件并发放成长值。 */
    void growthDue(Long userId, Long orderId, LocalDateTime confirmedAt, boolean unresolvedAfterSale,
                   List<RewardLine> lines);

    /** 确认退款后按订单项冲回相应积分与成长值。 */
    void refundConfirmed(Long userId, Long orderId, Long caseId, List<RewardLine> lines);
}
