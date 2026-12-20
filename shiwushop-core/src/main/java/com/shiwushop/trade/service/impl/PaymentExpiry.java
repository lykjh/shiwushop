package com.shiwushop.trade.service.impl;

import com.shiwushop.marketing.service.MarketingOrderSettlement;
import com.shiwushop.marketing.vo.MarketingOrderSource;

import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.entity.status.PaymentAttemptStatus;
import com.shiwushop.trade.mapper.order.OrderItemMapper;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.mapper.payment.PaymentAttemptMapper;
import com.shiwushop.payment.service.AlipayGateway;
import com.shiwushop.trade.service.OrderReversalService;
import lombok.RequiredArgsConstructor;
import com.shiwushop.product.service.ProductStockService;
import com.shiwushop.product.vo.stock.ReturnLine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 协调主动取消、超时关单和失败团退款接管。 */
@Component
@RequiredArgsConstructor
public class PaymentExpiry {
    private static final Logger log = LoggerFactory.getLogger(PaymentExpiry.class);
    /** 支付渠道查询结果中的交易已关闭状态。 */
    private static final String TRADE_CLOSED = "TRADE_CLOSED";
    /** 支付网关查询结果中的交易不存在状态，需结合订单与支付尝试判断后续处理。 */
    private static final String TRADE_NOT_FOUND = "NOT_FOUND";
    /** 超时未付款订单关单任务的认领租期。 */
    private static final Duration EXPIRY_CLAIM_LEASE = Duration.ofMinutes(2);
    /** 记录本轮是否先处理主动取消，使主动取消与到期关闭交替优先。 */
    private final AtomicInteger scanRound = new AtomicInteger();
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final PaymentAttemptMapper paymentMapper;
    private final AlipayGateway gateway;
    private final ProductStockService stock;
    private final PlatformTransactionManager transactionManager;
    private final Clock businessClock;
    private final MarketingOrderSettlement promotions;
    private final OrderReversalService reversals;
    private final PaymentConfirmation confirmation;
    /** 支付和退款批处理每轮扫描的时间预算，单位为毫秒，默认 20000。 */
    @Value("${shop.payment.scan-budget-ms:20000}")
    private long scanBudgetMillis = 20000;

    private Set<Long> cancellationCandidates() {
        List<Long> expired = orderMapper.selectExpiredIds(LocalDateTime.now(businessClock), 25);
        List<Long> requested = orderMapper.selectCancellationIds(25);
        boolean cancellationFirst = (scanRound.getAndIncrement() & 1) == 1;
        List<Long> left = cancellationFirst ? requested : expired;
        List<Long> right = cancellationFirst ? expired : requested;
        Set<Long> candidates = new LinkedHashSet<>(50);
        for (int i = 0; i < Math.max(left.size(), right.size()); i++) {
            if (i < left.size())
                candidates.add(left.get(i));
            if (i < right.size())
                candidates.add(right.get(i));
        }
        return candidates;
    }

    /** 每轮扫描最多 50 个过期订单，在时间预算内逐个核对并记录处理量。 */
    public void expireDueOrders() {
        long started = System.nanoTime();
        int processed = 0;
        int failed = 0;
        for (Long orderId : cancellationCandidates()) {
            // Finish the current order, but leave new work for the next scan after the budget.
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= scanBudgetMillis)
                break;
            processed++;
            try {
                expireOrder(orderId);
            } catch (BusinessException e) {
                failed++;
                log.warn("订单 {} 到期核对失败，将在下次扫描重试：{}", orderId, e.getMessage());
            }
        }
        for (Long orderId : orderMapper.selectFailedGroupRefundIds(25)) {
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= scanBudgetMillis)
                break;
            processed++;
            try {
                refundFailedGroup(orderId);
            } catch (BusinessException e) {
                failed++;
                log.warn("失败团订单 {} 退款待下轮重试：{}", orderId, e.getMessage());
            }
        }
        log.info("支付到期扫描 processed={} failed={} durationMs={} oldestPendingSeconds={}", processed, failed,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                orderMapper.oldestExpiredSeconds(LocalDateTime.now(businessClock)));
    }

    /** 接管成团失败前已付款的订单，以及提交退款责任后中断的迟付回调。 */
    private void refundFailedGroup(Long orderId) {
        Long saleId = new TransactionTemplate(transactionManager).execute(ignored -> {
            MarketingOrderSource source = promotions.lockSource(orderId);
            Order order = orderMapper.selectForUpdate(orderId);
            if (order == null || order.getStatus() != OrderStatus.PAID)
                return null;
            return confirmation.prepareFailedGroup(source, order, null);
        });
        if (saleId != null)
            reversals.refundFailedGroup(saleId);
    }

    /** 领取单笔订单的到期处理租约，完成后按令牌释放以防并发扫描。 */
    public void expireOrder(Long orderId) {
        String token = UUID.randomUUID().toString();
        LocalDateTime now = LocalDateTime.now(businessClock);
        if (orderMapper.claimExpiry(orderId, token, now, EXPIRY_CLAIM_LEASE.toSeconds()) != 1)
            return;
        try {
            expireClaimedOrder(orderId, token);
        } finally {
            orderMapper.releaseExpiry(orderId, token);
        }
    }

    /** 先查询或关闭渠道交易；只有确认未支付且已关闭时才取消订单。 */
    private void expireClaimedOrder(Long orderId, String token) {
        // 到期不等于渠道已关闭；未知支付结果必须留待下次扫描，不能直接归还库存。
        Order order = orderMapper.selectById(orderId);
        if (!isCancellationDue(order))
            return;
        PaymentAttempt attempt = paymentMapper.selectLatest(orderId);
        if (attempt == null || attempt.getStatus() == PaymentAttemptStatus.CLOSED) {
            cancel(orderId, attempt, CloseEvidence.NO_PENDING_ATTEMPT, token);
            return;
        }
        if (attempt.getStatus() != PaymentAttemptStatus.PENDING || !gateway.configured())
            return;
        if (!confirmation.currentGateway(attempt)) {
            log.warn("订单 {} 的支付渠道与当前配置不一致，保留待核对状态", orderId);
            return;
        }
        AlipayGateway.TradeResult result = gateway.query(attempt.getOutTradeNo());
        if (PaymentConfirmation.paid(result.status())) {
            confirmation.confirmPaid(attempt, result, new PaymentConfirmation.ExpiryClaim(token));
            return;
        }
        if (TRADE_NOT_FOUND.equals(result.status())) {
            if (qrCanNoLongerBePaid(order, attempt))
                cancel(orderId, attempt, CloseEvidence.QR_EXPIRED, token);
            return;
        }
        PaymentConfirmation.checkedResult(attempt, result);
        if (TRADE_CLOSED.equals(result.status())
                || ("WAIT_BUYER_PAY".equals(result.status()) && gateway.close(attempt.getOutTradeNo())))
            cancel(orderId, attempt, CloseEvidence.CHANNEL_CLOSED, token);
    }

    private enum CloseEvidence { NO_PENDING_ATTEMPT, CHANNEL_CLOSED, QR_EXPIRED }

    /** 渠道查无交易时，未保存结果的生成请求仍可能在途。锁内必须再次判断。 */
    private boolean qrCanNoLongerBePaid(Order order, PaymentAttempt attempt) {
        if (!isExpiredUnpaid(order) || !Boolean.TRUE.equals(attempt.getQrTimeoutGuaranteed()))
            return false;
        if (attempt.getQrExpiresAt() == null)
            return attempt.getQrClaimToken() == null;
        return !LocalDateTime.now(businessClock).isBefore(attempt.getQrExpiresAt());
    }

    /** 在独立事务中再次核对取消条件并归还库存。 */
    private void cancel(Long orderId, PaymentAttempt expected, CloseEvidence evidence, String expiryToken) {
        new TransactionTemplate(transactionManager).executeWithoutResult(
                ignored -> cancelInTransaction(orderId, expected, evidence, expiryToken));
    }

    /** 再次读取最新支付尝试，防止渠道查询期间出现新的支付或二维码。 */
    private void cancelInTransaction(Long orderId, PaymentAttempt expected, CloseEvidence evidence,
                                     String expiryToken) {
        promotions.lockSource(orderId);
        Order order = orderMapper.selectForUpdate(orderId);
        if (orderMapper.ownsExpiry(orderId, expiryToken) != 1)
            return;
        if (!isCancellationDue(order))
            return;
        PaymentAttempt latest = paymentMapper.selectLatestForUpdate(orderId);
        if (!closeForCancellation(order, latest, expected, evidence))
            return;
        if (orderMapper.markCancelled(orderId) != 1)
            return;
        restoreStock(order);
        if (Integer.valueOf(1).equals(order.getPricingVersion()))
            promotions.releaseUnpaid(orderId, order.getUserId());
        BusinessEventLog.committed("trade", "order_cancelled", "order", orderId);
    }

    /** 最新尝试和原查询要一致，已收款或核对期间更换尝试都不能释放库存。 */
    private boolean closeForCancellation(Order order, PaymentAttempt latest, PaymentAttempt expected,
                                         CloseEvidence evidence) {
        if (expected == null)
            return latest == null;
        if (latest == null || !expected.getId().equals(latest.getId()))
            return false;
        if (latest.getStatus() == PaymentAttemptStatus.CLOSED)
            return true;
        if (latest.getStatus() != PaymentAttemptStatus.PENDING || evidence == CloseEvidence.NO_PENDING_ATTEMPT)
            return false;
        confirmation.requireMatchingAttempt(order, latest, expected);
        if (evidence == CloseEvidence.QR_EXPIRED && !qrCanNoLongerBePaid(order, latest))
            return false;
        if (paymentMapper.markClosed(latest.getId()) != 1) {
            throw new BusinessException(409, "支付记录状态冲突");
        }
        return true;
    }

    /** 逐项返还已取消订单的库存，写库存流水并触发搜索刷新。 */
    private void restoreStock(Order order) {
        List<OrderItem> items = orderItemMapper.selectForOrder(order.getId());
        if (items.isEmpty())
            throw new BusinessException(409, "订单明细缺失");
        if (!"NORMAL".equals(order.getBusinessType()))
            return;
        stock.returnCancelledOrder(items.stream()
                .map(item -> new ReturnLine(item.getSkuId(), item.getId(), item.getQuantity(),
                        "ORDER_CANCEL_RETURN:" + order.getId() + ":" + item.getId()))
                .toList());
    }

    /** 取消请求和自然到期共享持久化租约。 */
    private boolean isCancellationDue(Order order) {
        return order != null && order.getStatus() == OrderStatus.UNPAID
                && (order.getCancelRequestedAt() != null || isExpiredUnpaid(order));
    }

    /** 判断订单是否未支付且已到支付截止时间。 */
    private boolean isExpiredUnpaid(Order order) {
        return order != null && order.getStatus() == OrderStatus.UNPAID && order.getPayExpiresAt() != null
                && !LocalDateTime.now(businessClock).isBefore(order.getPayExpiresAt());
    }
}
