package com.shiwushop.trade.service.impl;

import com.shiwushop.marketing.service.MarketingOrderSettlement;

import com.shiwushop.common.BusinessException;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.trade.entity.status.PaymentAttemptStatus;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.mapper.payment.PaymentAttemptMapper;
import com.shiwushop.payment.service.AlipayGateway;
import com.shiwushop.trade.vo.payment.PaymentCheckoutVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/** 二维码领取与回写分别使用短事务，渠道查询和生成在事务外执行。 */
@Component
@RequiredArgsConstructor
public class PaymentQrCheckout {
    // 租约只决定何时允许接管；迟到结果仍由令牌和订单状态拒绝写回。
    /** 支付二维码创建任务的认领租期。 */
    private static final Duration QR_CLAIM_LEASE = Duration.ofMinutes(2);

    private final OrderMapper orderMapper;
    private final PaymentAttemptMapper paymentMapper;
    private final AlipayGateway gateway;
    private final PlatformTransactionManager transactionManager;
    private final Clock businessClock;
    private final MarketingOrderSettlement promotions;
    private final PaymentConfirmation confirmation;

    /** 获取或恢复二维码生成租约；渠道调用在数据库事务外进行，结果再回写。 */
    public PaymentCheckoutVO checkoutPage(String outTradeNo) {
        PaymentAttempt attempt = paymentMapper.selectByOutTradeNo(outTradeNo);
        if (attempt == null || attempt.getStatus() != PaymentAttemptStatus.PENDING) {
            throw new BusinessException(404, "支付记录不存在");
        }
        QrCheckout checkout = new TransactionTemplate(transactionManager).execute(
                ignored -> claimCheckout(attempt));
        if (checkout.qrCode() != null) {
            return new PaymentCheckoutVO(checkout.qrCode(), checkout.amount(), checkout.payExpiresAt(),
                    gateway.channel());
        }
        if (checkout.recover())
            recover(attempt, checkout.token());
        AlipayGateway.QrCode qrCode = gateway.qrCode(outTradeNo, checkout.amount(), checkout.payExpiresAt());
        QrCheckout saved = new TransactionTemplate(transactionManager).execute(
                ignored -> saveCheckoutQr(attempt, checkout.token(), qrCode));
        return new PaymentCheckoutVO(saved.qrCode(), saved.amount(), saved.payExpiresAt(), gateway.channel());
    }

    /** 进程中断时渠道可能已受理，先按原商户单号核对。迟到结果只能由当前持有者写回。 */
    private void recover(PaymentAttempt attempt, String token) {
        AlipayGateway.TradeResult result = gateway.query(attempt.getOutTradeNo());
        if ("NOT_FOUND".equals(result.status()))
            return;
        PaymentConfirmation.QrClaim claim = new PaymentConfirmation.QrClaim(token);
        if (PaymentConfirmation.paid(result.status())) {
            confirmation.confirmPaid(attempt, result, claim);
            throw new BusinessException(409, "订单已支付");
        }
        PaymentConfirmation.checkedResult(attempt, result);
        if ("TRADE_CLOSED".equals(result.status())) {
            confirmation.markClosed(attempt, claim);
            throw new BusinessException(409, "支付记录已关闭");
        }
        if (!"WAIT_BUYER_PAY".equals(result.status()))
            throw new BusinessException(503, "支付状态待核对");
    }

    private record Pending(Order order, PaymentAttempt attempt, LocalDateTime now) {}

    private Pending lockPayable(PaymentAttempt attempt) {
        promotions.lockSource(attempt.getOrderId());
        Order order = orderMapper.selectForUpdate(attempt.getOrderId());
        PaymentAttempt latest = paymentMapper.selectLatestForUpdate(attempt.getOrderId());
        LocalDateTime now = LocalDateTime.now(businessClock);
        if (order == null || !order.payableAt(now))
            throw new BusinessException(409, "订单不可支付", Map.of("reason", "INVALID_STATE"), null);
        if (latest == null || latest.getStatus() != PaymentAttemptStatus.PENDING)
            throw new BusinessException(409, "支付记录状态冲突");
        confirmation.requireGateway();
        confirmation.requireMatchingAttempt(order, latest, attempt);
        return new Pending(order, latest, now);
    }

    /** 锁定订单与最新支付尝试，复用有效二维码或领取一次生成租约。 */
    private QrCheckout claimCheckout(PaymentAttempt attempt) {
        Pending pending = lockPayable(attempt);
        PaymentAttempt latest = pending.attempt();
        LocalDateTime now = pending.now();
        LocalDateTime deadline = pending.order().getPayExpiresAt();
        if (latest.getQrCode() != null) {
            if (latest.getQrExpiresAt() == null || !now.isBefore(latest.getQrExpiresAt())) {
                throw new BusinessException(409, "二维码已过期，请重新下单");
            }
            return new QrCheckout(latest.getQrCode(), latest.getAmount(), deadline, null, false);
        }
        boolean recover = latest.getQrClaimToken() != null;
        String token = UUID.randomUUID().toString();
        if (paymentMapper.claimQrCode(latest.getId(), token, now.plus(QR_CLAIM_LEASE), now) != 1) {
            throw new BusinessException(409, "二维码生成中，请稍后重试");
        }
        return new QrCheckout(null, latest.getAmount(), deadline, token, recover);
    }

    /** 核对租约、订单和二维码有效期后保存渠道结果，拒绝迟到写回。 */
    private QrCheckout saveCheckoutQr(PaymentAttempt attempt, String token, AlipayGateway.QrCode qrCode) {
        Pending pending = lockPayable(attempt);
        confirmation.requireQrClaim(pending.attempt(), new PaymentConfirmation.QrClaim(token));
        LocalDateTime deadline = pending.order().getPayExpiresAt();
        if (qrCode == null || qrCode.value() == null || qrCode.value().isBlank()) {
            throw new BusinessException(503, "支付宝二维码结果无效");
        }
        LocalDateTime qrExpiresAt = qrCode.expiresAt();
        if (qrExpiresAt == null || !pending.now().isBefore(qrExpiresAt)
                || qrExpiresAt.isAfter(deadline)) {
            throw new BusinessException(503, "支付宝二维码有效期无效");
        }
        if (paymentMapper.storeQrCode(attempt.getId(), qrCode.value(), qrExpiresAt, token) != 1) {
            throw new BusinessException(409, "支付记录状态冲突");
        }
        return new QrCheckout(qrCode.value(), pending.attempt().getAmount(), deadline, null, false);
    }

    private record QrCheckout(String qrCode, BigDecimal amount, LocalDateTime payExpiresAt,
                              String token, boolean recover) {
    }
}
