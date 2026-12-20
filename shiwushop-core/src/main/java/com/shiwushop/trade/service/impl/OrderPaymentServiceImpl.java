package com.shiwushop.trade.service.impl;

import com.shiwushop.marketing.service.MarketingOrderSettlement;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shiwushop.trade.vo.payment.PaymentStartVO;
import com.shiwushop.trade.vo.payment.PaymentStatusVO;
import com.shiwushop.common.BusinessException;
import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.entity.status.PaymentAttemptStatus;
import com.shiwushop.trade.mapper.order.OrderItemMapper;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.mapper.payment.PaymentAttemptMapper;
import com.shiwushop.payment.service.AlipayGateway;
import com.shiwushop.trade.vo.payment.PaymentCheckoutVO;
import com.shiwushop.trade.service.OrderPaymentService;
import com.shiwushop.trade.service.OrderReversalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderPaymentServiceImpl implements OrderPaymentService {
    /** 本类日志记录器，供业务事件或故障诊断使用。 */
    private static final Logger log = LoggerFactory.getLogger(OrderPaymentServiceImpl.class);
    /** 支付渠道查询结果中的交易已关闭状态。 */
    private static final String TRADE_CLOSED = "TRADE_CLOSED";
    /** 支付网关查询结果中的交易不存在状态，需结合订单与支付尝试判断后续处理。 */
    private static final String TRADE_NOT_FOUND = "NOT_FOUND";

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final PaymentAttemptMapper paymentMapper;
    private final AlipayGateway gateway;
    private final PlatformTransactionManager transactionManager;
    private final AccountAccess accountAccess;
    private final Clock businessClock;
    private final MarketingOrderSettlement promotions;
    private final OrderReversalService reversals;
    private final PaymentConfirmation confirmation;
    private final PaymentQrCheckout qrCheckout;
    private final PaymentExpiry expiry;

    /** 零现金订单同事务停止履约；现金订单保存取消意图后再核对渠道。 */
    @Override
    public String cancelOrder(Long userId, Long orderId) {
        accountAccess.checkActive(userId);
        // 活动来源查询早于订单锁，等锁后必须能看到其他事务刚提交的售后占用。
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        String state = transaction.execute(ignored -> requestCancellation(userId, orderId));
        if ("CANCELLED".equals(state))
            return state;
        try {
            expireOrder(orderId);
        } catch (BusinessException e) {
            if (e.getCode() != 503)
                throw e;
            log.warn("订单 {} 取消核对暂不可用，将在下次扫描重试", orderId);
        }
        Order order = ownedOrder(userId, orderId);
        if (order.getStatus() == OrderStatus.CANCELLED)
            return "CANCELLED";
        if (order.getStatus() != OrderStatus.UNPAID)
            throw new BusinessException(409, "订单不可取消");
        return "CANCEL_PENDING";
    }

    private String requestCancellation(Long userId, Long orderId) {
        promotions.lockSource(orderId);
        Order order = orderMapper.selectForUpdate(orderId);
        if (order == null || !userId.equals(order.getUserId()))
            throw new BusinessException(404, "订单不存在");
        if (order.getStatus() == OrderStatus.CANCELLED)
            return "CANCELLED";
        if (order.getStatus() == OrderStatus.PAID
                && ("ZERO_CASH".equals(order.getSettlementKind())
                || "POINTS".equals(order.getSettlementKind()))) {
            stopZeroCash(order);
            return "CANCELLED";
        }
        if (order.getStatus() != OrderStatus.UNPAID)
            throw new BusinessException(409, "订单不可取消");
        orderMapper.requestCancellation(orderId, LocalDateTime.now(businessClock));
        return "CANCEL_PENDING";
    }

    private void stopZeroCash(Order order) {
        if ("STOPPED".equals(order.getFulfillmentState()))
            return;
        Long orderId = order.getId();
        reversals.cancelUnshippedZeroCash(order, orderItemMapper.selectForOrder(orderId));
        if (orderMapper.stopZeroCashFulfillment(orderId) != 1)
            throw new BusinessException(409, "订单履约状态冲突");
        order.setFulfillmentState("STOPPED");
    }

    /** 锁定买家订单，复用待支付尝试或创建新尝试，并返回收银页地址。 */
    @Override
    @Transactional
    public PaymentStartVO start(Long userId, Long orderId) {
        accountAccess.checkActive(userId);
        promotions.lockSource(orderId);
        Order order = orderMapper.selectForUpdate(orderId);
        if (order == null || !userId.equals(order.getUserId()))
            throw new BusinessException(404, "订单不存在");
        if (!order.payableAt(LocalDateTime.now(businessClock))) {
            throw new BusinessException(409, "订单不可支付", Map.of("reason", "INVALID_STATE"), null);
        }
        confirmation.requireGateway();
        PaymentAttempt attempt = paymentMapper.selectLatestForUpdate(orderId);
        if ("LOCAL_SIMULATION".equals(gateway.channel()) && attempt != null
                && !"LOCAL_SIMULATION".equals(attempt.getChannel()))
            throw new BusinessException(409, "正式渠道订单不能改用模拟支付");
        if (attempt == null || attempt.getStatus() == PaymentAttemptStatus.CLOSED) {
            attempt = new PaymentAttempt();
            attempt.setOrderId(orderId);
            attempt.setChannel(gateway.channel());
            attempt.setOutTradeNo(("LOCAL_SIMULATION".equals(gateway.channel()) ? "LOCAL_SIMULATION" : "SHIWUSHOP")
                    + UUID.randomUUID().toString().replace("-", ""));
            attempt.setAppId(gateway.appId());
            attempt.setSellerId(gateway.sellerId());
            attempt.setAmount(order.getTotalAmount());
            attempt.setStatus(PaymentAttemptStatus.PENDING);
            attempt.setQrTimeoutGuaranteed(true);
            paymentMapper.insert(attempt);
        } else if (attempt.getStatus() != PaymentAttemptStatus.PENDING) {
            throw new BusinessException(409, "支付记录状态异常");
        } else {
            confirmation.requireOrderAmount(order, attempt);
        }
        return new PaymentStartVO(attempt.getId(), orderId, attempt.getChannel(), attempt.getStatus().name(),
                "/payments/checkout/" + attempt.getOutTradeNo());
    }

    @Override
    public PaymentCheckoutVO checkoutPage(String outTradeNo) {
        return qrCheckout.checkoutPage(outTradeNo);
    }

    /** 返回当前买家订单及最近一次支付尝试状态，不请求支付渠道。 */
    @Override
    public PaymentStatusVO status(Long userId, Long orderId) {
        Order order = ownedOrder(userId, orderId);
        return statusOf(order);
    }

    /** 对待支付尝试主动查渠道并同步结果，再返回最新订单状态。 */
    @Override
    public PaymentStatusVO sync(Long userId, Long orderId) {
        Order order = ownedOrder(userId, orderId);
        if (order.getPayExpiresAt() == null)
            throw new BusinessException(409, "历史订单不可同步支付");
        PaymentAttempt attempt = paymentMapper.selectLatest(orderId);
        if (attempt == null)
            throw new BusinessException(409, "尚未发起支付");
        if (attempt.getStatus() == PaymentAttemptStatus.PENDING) {
            confirmation.requireGateway();
            confirmation.requireCurrentGateway(attempt);
            applyQueryResult(attempt, gateway.query(attempt.getOutTradeNo()));
        }
        return statusOf(ownedOrder(userId, orderId));
    }

    /** 仅本地模拟渠道允许显式确认；查询和创建支付尝试都不会调用此方法。 */
    @Override
    public PaymentStatusVO simulate(Long userId, Long orderId) {
        ownedOrder(userId, orderId);
        if (!"LOCAL_SIMULATION".equals(gateway.channel()))
            throw new BusinessException(404, "本地模拟支付未启用");
        PaymentAttempt attempt = paymentMapper.selectLatest(orderId);
        if (attempt == null)
            throw new BusinessException(409, "请先创建模拟支付单");
        confirmation.requireCurrentGateway(attempt);
        confirmation.confirmPaid(attempt, new AlipayGateway.TradeResult("TRADE_SUCCESS", attempt.getOutTradeNo(),
                "LOCAL_SIMULATION_" + attempt.getId(), attempt.getAmount()));
        return statusOf(ownedOrder(userId, orderId));
    }

    /** 验签并核对商户、商户单号与金额，按支付或关闭通知更新订单。 */
    @Override
    public void notifyPaid(Map<String, String> form) {
        // 回调必须先验签，再核对商户身份、订单号和金额，不能仅凭“支付成功”字段入账。
        confirmation.requireGateway();
        if (!gateway.verify(form))
            throw new BusinessException(400, "支付通知验签失败");
        String outTradeNo = form.get("out_trade_no");
        PaymentAttempt attempt = outTradeNo == null ? null : paymentMapper.selectByOutTradeNo(outTradeNo);
        if (attempt == null || !confirmation.currentGateway(attempt)
                || !attempt.getAppId().equals(form.get("app_id"))
                || !attempt.getSellerId().equals(form.get("seller_id"))
                || !sameAmount(attempt.getAmount(), form.get("total_amount"))) {
            throw new BusinessException(400, "支付通知不匹配");
        }
        String tradeStatus = form.get("trade_status");
        if (PaymentConfirmation.paid(tradeStatus)) {
            confirmation.confirmPaid(attempt, new AlipayGateway.TradeResult(tradeStatus, outTradeNo,
                    form.get("trade_no"), attempt.getAmount()));
        } else if (TRADE_CLOSED.equals(tradeStatus)) {
            confirmation.markClosed(attempt, null);
        } else {
            throw new BusinessException(400, "支付通知状态无效");
        }
    }

    @Override
    public void expireDueOrders() {
        expiry.expireDueOrders();
    }

    @Override
    public void expireOrder(Long orderId) {
        expiry.expireOrder(orderId);
    }

    /** 根据渠道查询结果确认支付或关闭尝试，未知状态留待后续核对。 */
    private void applyQueryResult(PaymentAttempt attempt, AlipayGateway.TradeResult result) {
        if (PaymentConfirmation.paid(result.status())) {
            confirmation.confirmPaid(attempt, result);
            return;
        }
        if (!TRADE_NOT_FOUND.equals(result.status()))
            PaymentConfirmation.checkedResult(attempt, result);
        if (TRADE_CLOSED.equals(result.status())) {
            confirmation.markClosed(attempt, null);
        }
    }

    /** 按十进制金额比较通知金额，格式非法时视为不匹配。 */
    private boolean sameAmount(BigDecimal expected, String value) {
        if (value == null)
            return false;
        try {
            return expected.compareTo(new BigDecimal(value)) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 组合订单状态与最近支付尝试，供买家轮询。 */
    private PaymentStatusVO statusOf(Order order) {
        PaymentAttempt attempt = paymentMapper.selectLatest(order.getId());
        return new PaymentStatusVO(order.getId(), order.getStatus().name(), order.getPayExpiresAt(),
                attempt == null ? null : new PaymentStatusVO.Payment(attempt.getId(),
                        attempt.getChannel(), attempt.getStatus().name(), attempt.getPaidAt()));
    }

    /** 按买家 ID 查询有效账号的订单，隐藏其他用户的订单。 */
    private Order ownedOrder(Long userId, Long orderId) {
        accountAccess.checkActive(userId);
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getId, orderId).eq(Order::getUserId, userId));
        if (order == null)
            throw new BusinessException(404, "订单不存在");
        return order;
    }
}
