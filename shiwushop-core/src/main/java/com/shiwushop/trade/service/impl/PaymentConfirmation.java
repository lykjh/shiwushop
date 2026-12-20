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
import com.shiwushop.product.vo.stock.ProductSale;
import com.shiwushop.member.service.MemberRewardService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.Clock;
import java.util.List;

/** 回调、主动查询、二维码恢复与到期扫描共用的记账入口。按营销来源、订单、支付尝试顺序加锁。 */
@Component
@RequiredArgsConstructor
public class PaymentConfirmation {
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final PaymentAttemptMapper paymentMapper;
    private final AlipayGateway gateway;
    private final ProductStockService stock;
    private final PlatformTransactionManager transactionManager;
    private final Clock businessClock;
    private final MemberRewardService memberRewards;
    private final MarketingOrderSettlement promotions;
    private final OrderReversalService reversals;

    void confirmPaid(PaymentAttempt attempt, AlipayGateway.TradeResult result) {
        confirmPaid(attempt, result, null);
    }

    void confirmPaid(PaymentAttempt attempt, AlipayGateway.TradeResult result, Claim claim) {
        checkedResult(attempt, result);
        if (!paid(result.status()) || result.tradeNo() == null || result.tradeNo().isBlank())
            throw new BusinessException(400, "支付结果无效");
        Long failedGroupSale = new TransactionTemplate(transactionManager).execute(
                ignored -> confirmPaidInTransaction(attempt, result.tradeNo(), claim));
        if (failedGroupSale != null)
            reversals.refundFailedGroup(failedGroupSale);
    }

    sealed interface Claim permits ExpiryClaim, QrClaim {}
    record ExpiryClaim(String token) implements Claim {}
    record QrClaim(String token) implements Claim {}

    private Long confirmPaidInTransaction(PaymentAttempt attempt, String tradeNo, Claim claim) {
        Long orderId = attempt.getOrderId();
        MarketingOrderSource source = promotions.lockSource(orderId);
        Order order = orderMapper.selectForUpdate(orderId);
        if (claim instanceof ExpiryClaim expiry && orderMapper.ownsExpiry(orderId, expiry.token()) != 1)
            return null;
        PaymentAttempt current = paymentMapper.selectLatestForUpdate(orderId);
        requireMatchingAttempt(order, current, attempt);
        if (claim instanceof QrClaim qr)
            requireQrClaim(current, qr);
        if (current.getStatus() == PaymentAttemptStatus.SUCCESS && order.getStatus() == OrderStatus.PAID
                && tradeNo.equals(current.getAlipayTradeNo()))
            return prepareFailedGroup(source, order, null);
        if (order.getStatus() != OrderStatus.UNPAID || current.getStatus() != PaymentAttemptStatus.PENDING)
            throw new BusinessException(409, "订单支付状态冲突");
        LocalDateTime paidAt = LocalDateTime.now(businessClock);
        if ("LOCAL_SIMULATION".equals(current.getChannel()) && !order.payableAt(paidAt))
            throw new BusinessException(409, "订单已取消、正在取消或已过期，不能模拟付款");
        if (paymentMapper.markSuccess(current.getId(), tradeNo, paidAt) != 1
                || orderMapper.markPaid(order.getId(), paidAt) != 1) {
            throw new BusinessException(409, "订单支付状态冲突");
        }
        if ("LOCAL_SIMULATION".equals(current.getChannel()))
            paymentMapper.auditSimulation(order.getUserId(), order.getId(), current.getId(), paidAt);
        List<OrderItem> items = orderItemMapper.selectForOrder(order.getId());
        memberRewards.paymentConfirmed(order.getUserId(), order.getId(), paidAt,
                orderItemMapper.rewardLines(order.getId()));
        stock.recordSales(items.stream().map(item -> new ProductSale(item.getProductId(), item.getQuantity())).toList());
        if (Integer.valueOf(1).equals(order.getPricingVersion()))
            promotions.confirmPaid(order.getId(), order.getUserId());
        if (source != null && source.groupId() != null)
            orderMapper.releaseSucceededGroup(source.groupId());
        BusinessEventLog.committed("trade", "order_paid", "order", orderId);
        return prepareFailedGroup(source, order, items);
    }

    Long prepareFailedGroup(MarketingOrderSource source, Order order, List<OrderItem> items) {
        if (source == null || source.groupId() == null || !"FAILED".equals(orderMapper.groupStatus(source.groupId())))
            return null;
        return reversals.prepareFailedGroupRefund(order, items == null ? orderItemMapper.selectForOrder(order.getId()) : items);
    }

    void markClosed(PaymentAttempt attempt, QrClaim claim) {
        new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
            promotions.lockSource(attempt.getOrderId());
            Order order = orderMapper.selectForUpdate(attempt.getOrderId());
            PaymentAttempt current = paymentMapper.selectLatestForUpdate(attempt.getOrderId());
            if (order == null || current == null || !attempt.getId().equals(current.getId())
                    || order.getStatus() == OrderStatus.PAID || current.getStatus() != PaymentAttemptStatus.PENDING)
                return;
            requireMatchingAttempt(order, current, attempt);
            if (claim != null)
                requireQrClaim(current, claim);
            if (paymentMapper.markClosed(current.getId()) != 1)
                throw new BusinessException(409, "支付记录状态冲突");
        });
    }

    void requireMatchingAttempt(Order order, PaymentAttempt current, PaymentAttempt expected) {
        if (order == null || current == null || !expected.getId().equals(current.getId()))
            throw new BusinessException(409, "支付记录不存在");
        requireOrderAmount(order, current);
        if (!current.getOutTradeNo().equals(expected.getOutTradeNo())
                || current.getAmount().compareTo(expected.getAmount()) != 0)
            throw new BusinessException(409, "支付记录与订单不匹配");
    }

    void requireOrderAmount(Order order, PaymentAttempt current) {
        requireCurrentGateway(current);
        if (current.getAmount().compareTo(order.getTotalAmount()) != 0)
            throw new BusinessException(409, "支付记录与订单不匹配");
    }

    void requireQrClaim(PaymentAttempt current, QrClaim claim) {
        if (!current.ownsQrClaim(claim.token(), LocalDateTime.now(businessClock)))
            throw new BusinessException(409, "支付记录状态冲突");
    }

    /** 核对渠道查询返回的商户单号和金额，防止错误交易入账。 */
    static void checkedResult(PaymentAttempt attempt, AlipayGateway.TradeResult result) {
        if (!attempt.getOutTradeNo().equals(result.outTradeNo())
                || result.amount() == null || attempt.getAmount().compareTo(result.amount()) != 0) {
            throw new BusinessException(400, "支付宝交易信息不匹配");
        }
    }

    /** 识别渠道的两种支付成功状态。 */
    static boolean paid(String status) {
        return "TRADE_SUCCESS".equals(status) || "TRADE_FINISHED".equals(status);
    }

    /** 渠道未配置时拒绝需要与支付平台交互的操作。 */
    void requireGateway() {
        if (!gateway.configured())
            throw new BusinessException(503, "支付渠道未配置");
    }

    /** 阻止旧商户配置下的支付尝试使用当前渠道配置继续处理。 */
    void requireCurrentGateway(PaymentAttempt attempt) {
        if (!currentGateway(attempt))
            throw new BusinessException(409, "支付渠道配置已变化");
    }

    /** 对比支付尝试记录的渠道、应用和商户身份。 */
    boolean currentGateway(PaymentAttempt attempt) {
        return gateway.channel().equals(attempt.getChannel())
                && gateway.appId().equals(attempt.getAppId())
                && gateway.sellerId().equals(attempt.getSellerId());
    }
}
