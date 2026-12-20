package com.shiwushop.aftersale.service.impl;

import com.shiwushop.marketing.service.MarketingOrderSettlement;

import com.shiwushop.aftersale.dto.AdminRefundReconcileDTO;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import com.shiwushop.aftersale.entity.refund.RefundAttempt;
import com.shiwushop.aftersale.entity.status.AfterSaleStatus;
import com.shiwushop.aftersale.entity.status.RefundAttemptStatus;
import com.shiwushop.aftersale.mapper.AfterSaleAuditMapper;
import com.shiwushop.aftersale.mapper.AfterSaleCaseMapper;
import com.shiwushop.aftersale.mapper.refund.RefundAttemptMapper;
import com.shiwushop.payment.service.RefundGateway;
import com.shiwushop.aftersale.service.AfterSaleTimeoutService;
import lombok.RequiredArgsConstructor;
import com.shiwushop.trade.service.AfterSaleOrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 事务内登记退款，事务外请求或查询渠道，最后在原订单锁下结算。 */
@Slf4j
@Component
@RequiredArgsConstructor
class RefundWorkflow {
    /** 退款对账任务的认领租期；到期后允许其他执行者接管。 */
    private static final Duration RECONCILE_CLAIM_LEASE = Duration.ofMinutes(2);
    private final AfterSaleCaseMapper cases;
    private final AfterSaleTimeoutService timeouts;
    private final RefundAttemptMapper refunds;
    private final AfterSaleAuditMapper audit;
    private final RefundGateway gateway;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final AfterSaleOrderService orderAccess;
    private final MarketingOrderSettlement promotions;
    private final AfterSaleAccess access;
    private final RefundCompletion completion;

    /** 支付和退款批处理每轮扫描的时间预算，单位为毫秒，默认 20000。 */
    @Value("${shop.payment.scan-budget-ms:20000}")
    private long scanBudgetMillis = 20000;

    void refund(Long merchantId, Long shopId, Long caseId) {
        execute(merchantId, shopId, caseId, false);
    }

    void refundFailedGroup(Long caseId) {
        execute(null, null, caseId, true);
    }

    private void execute(Long merchantId, Long shopId, Long caseId, boolean system) {
        // 先提交本地退款尝试，再调用外部渠道；超时也保留同一请求号供查询和重试。
        var transaction = tx();
        // 等锁前的售后查询不能使后续读取漏掉已提交的退款尝试。
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        RefundContext context = transaction.execute(status -> prepareRefund(merchantId, shopId, caseId, system));
        if (context == null)
            return;
        if (context.newAttempt()) {
            submitRefund(context);
            return;
        }
        if (!ready(context.attempt()))
            return;
        // 渠道未返回可用的查询结果时留待下次核对。重发也只能使用原请求号。
        if (queryAndSettle(context, null) == QueryOutcome.UNCONFIRMED)
            submitRefund(context);
    }

    private boolean ready(RefundAttempt attempt) {
        return !LocalDateTime.now(clock).isBefore(attempt.getRequestedAt().plusSeconds(10));
    }

    /** 锁定订单和售后申请，复用现有尝试或创建金额不超出原支付的退款请求。 */
    private RefundContext prepareRefund(Long merchantId, Long shopId, Long caseId, boolean system) {
        AfterSaleCase found = access.requireCase(caseId);
        if (system && !"GROUP_FAILED".equals(found.getCaseOrigin()))
            throw new BusinessException(409, "非失败团系统退款");
        if (!system)
            access.merchantOrderForUpdate(merchantId, shopId, found.getOrderId());
        promotions.lockSource(found.getOrderId());
        Order order = orderAccess.lock(found.getOrderId());
        AfterSaleCase sale = cases.selectForUpdate(caseId);
        if (sale.getStatus() == AfterSaleStatus.REFUNDED)
            return null;
        if (sale.getStatus() != AfterSaleStatus.REFUNDING)
            throw new BusinessException(409, "售后尚未进入退款阶段");
        if (sale.getRefundAmount().signum() == 0
                && ("ZERO_CASH".equals(sale.getCaseOrigin()) || "POINTS".equals(sale.getCaseOrigin()))) {
            var now = LocalDateTime.now(clock);
            if (cases.markRefunded(sale.getId(), now) != 1)
                throw new BusinessException(409, "售后状态冲突");
            completion.complete(order, sale);
            audit.record(merchantId, "REFUND_SUCCEEDED", sale.getId(), "零现金售后完成", now);
            return null;
        }
        if (!gateway.configured())
            throw new BusinessException(503, "退款渠道未配置");
        PaymentAttempt paid = orderAccess.paidAttempt(order);
        RefundAttempt attempt = refunds.selectLatest(caseId);
        if (attempt == null)
            return createAttempt(sale, paid, merchantId, system);
        if (attempt.getStatus() == RefundAttemptStatus.SUCCESS)
            throw new BusinessException(409, "退款记录与售后状态不一致");
        if (attempt.getStatus() == RefundAttemptStatus.FAILED)
            throw new BusinessException(409, "退款记录已标记失败，需要人工核查");
        return existing(sale, attempt, paid);
    }

    private RefundContext existing(AfterSaleCase sale, RefundAttempt attempt, PaymentAttempt paid) {
        if (!attempt.getPaymentAttemptId().equals(paid.getId())
                || attempt.getAmount().compareTo(sale.getRefundAmount()) != 0)
            throw new BusinessException(409, "退款记录金额或原支付不一致");
        return new RefundContext(attempt, paid, false);
    }

    private RefundContext createAttempt(AfterSaleCase sale, PaymentAttempt paid, Long merchantId, boolean system) {
        Long caseId = sale.getId();
        BigDecimal successful = refunds.successfulAmount(sale.getOrderId());
        if (successful.add(sale.getRefundAmount()).compareTo(paid.getAmount()) > 0)
            throw new BusinessException(409, "退款累计金额超过支付金额");
        RefundAttempt attempt = new RefundAttempt();
        attempt.setCaseId(caseId);
        attempt.setPaymentAttemptId(paid.getId());
        attempt.setOutRequestNo(("LOCAL_SIMULATION".equals(paid.getChannel()) ? "LOCAL_SIMULATIONR" : "SHIWUSHOPR")
                + UUID.randomUUID().toString().replace("-", ""));
        attempt.setAmount(sale.getRefundAmount());
        attempt.setStatus(RefundAttemptStatus.PENDING);
        attempt.setRequestedAt(LocalDateTime.now(clock).withNano(0));
        refunds.insert(attempt);
        timeouts.onStageChanged(caseId);
        String reason = system ? "失败团自动发起退款" : "商家发起退款";
        if ("LOCAL_SIMULATION".equals(paid.getChannel()))
            reason = "发起模拟退款（不退真实资金）";
        audit.record(merchantId, "REFUND_REQUESTED", caseId, reason, attempt.getRequestedAt());
        BusinessEventLog.committed("aftersale", "refund_requested", "refund", attempt.getId());
        return new RefundContext(attempt, paid, true);
    }

    private void submitRefund(RefundContext context) {
        RefundGateway.Result result;
        try {
            result = gateway.refund(context.payment().getOutTradeNo(),
                    context.payment().getAlipayTradeNo(), context.attempt().getOutRequestNo(),
                    context.attempt().getAmount());
        } catch (BusinessException unknown) {
            if (unknown.getCode() != 503)
                throw unknown;
            log.warn("退款调用结果未知，attemptId={}", context.attempt().getId(), unknown);
            markUnknown(context.attempt(), null);
            return;
        }
        applyGatewayResult(context, result, false, null);
    }

    void syncRefund(Long merchantId, Long shopId, Long caseId) {
        RefundContext context = tx().execute(status -> {
            AfterSaleCase sale = access.requireCase(caseId);
            Order order = access.merchantOrderForUpdate(merchantId, shopId, sale.getOrderId());
            if (sale.getStatus() == AfterSaleStatus.REFUNDED)
                return null;
            RefundAttempt attempt = refunds.selectLatest(caseId);
            if (attempt == null || sale.getStatus() != AfterSaleStatus.REFUNDING)
                throw new BusinessException(409, "尚未发起退款");
            if (attempt.getStatus() == RefundAttemptStatus.SUCCESS)
                return null;
            if (attempt.getStatus() == RefundAttemptStatus.FAILED)
                throw new BusinessException(409, "退款记录已标记失败，需要人工核查");
            return ready(attempt) ? existing(sale, attempt, orderAccess.paidAttempt(order)) : null;
        });
        if (context != null)
            queryAndSettle(context, null);
    }

    void reconcileRefund(Long adminId, Long caseId, AdminRefundReconcileDTO request) {
        RefundContext context = tx().execute(status -> {
            AfterSaleCase sale = cases.selectForUpdate(caseId);
            if (sale == null)
                throw new BusinessException(404, "售后申请不存在");
            RefundAttempt attempt = refunds.selectLatest(caseId);
            if (sale.getStatus() == AfterSaleStatus.REFUNDED
                    && attempt != null && attempt.getStatus() == RefundAttemptStatus.SUCCESS)
                return null;
            if (sale.getStatus() != AfterSaleStatus.REFUNDING
                    || attempt == null || attempt.getStatus() != RefundAttemptStatus.FAILED)
                throw new BusinessException(409, "售后没有待人工核查的失败退款");
            if (!gateway.configured())
                throw new BusinessException(503, "退款渠道未配置");
            PaymentAttempt paid = orderAccess.paidAttempt(orderAccess.find(sale.getOrderId()));
            return existing(sale, attempt, paid);
        });
        if (context == null)
            return;
        RefundAttempt attempt = context.attempt();
        if (!ready(attempt))
            throw new BusinessException(409, "距发起退款不足十秒，请稍后核对");
        RefundGateway.Result result = gateway.query(context.payment().getOutTradeNo(),
                context.payment().getAlipayTradeNo(), attempt.getOutRequestNo());
        String reason = request.reason().strip();
        if (result.succeeded()) {
            settleSuccess(context, result, true, null, adminId, reason);
            return;
        }
        if (request.action() == AdminRefundReconcileDTO.Action.VERIFY)
            throw new BusinessException(409, "渠道尚未确认该笔退款成功");

        // 使用原请求号重发，同一售后只允许一个管理员把 FAILED 重新置为待定。
        boolean reopened = Boolean.TRUE.equals(tx().execute(status -> {
            AfterSaleCase sale = cases.selectForUpdate(caseId);
            if (sale.getStatus() != AfterSaleStatus.REFUNDING)
                return false;
            LocalDateTime now = LocalDateTime.now(clock).withNano(0);
            if (refunds.reopenFailed(attempt.getId(), attempt.getRequestedAt(), now) != 1)
                return false;
            attempt.setRequestedAt(now);
            audit.record(adminId, "REFUND_ADMIN_RETRY", caseId, reason, now);
            return true;
        }));
        if (reopened)
            submitRefund(context);
    }

    private enum QueryOutcome { SETTLED, UNCONFIRMED, UNAVAILABLE }

    /** 查询渠道结果；自动对账时用租约令牌阻止过期任务写入。 */
    private QueryOutcome queryAndSettle(RefundContext context, String reconcileToken) {
        RefundGateway.Result result;
        try {
            result = gateway.query(context.payment().getOutTradeNo(),
                    context.payment().getAlipayTradeNo(), context.attempt().getOutRequestNo());
        } catch (BusinessException unknown) {
            if (unknown.getCode() != 503)
                throw unknown;
            log.warn("退款查询结果未知，attemptId={}", context.attempt().getId(), unknown);
            markUnknown(context.attempt(), reconcileToken);
            return QueryOutcome.UNAVAILABLE;
        }
        // 本地校验和事务提交失败交给上层处理，不伪装成渠道超时。
        return applyGatewayResult(context, result, true, reconcileToken);
    }

    private QueryOutcome applyGatewayResult(RefundContext context, RefundGateway.Result result, boolean fromQuery,
                                       String reconcileToken) {
        var attempt = context.attempt();
        if (result.succeeded()) {
            settleSuccess(context, result, fromQuery, reconcileToken, null, null);
            return QueryOutcome.SETTLED;
        }
        if (result.outcome() != RefundGateway.Outcome.FAILED
                || !context.payment().getOutTradeNo().equals(result.outTradeNo())
                || !context.payment().getAlipayTradeNo().equals(result.tradeNo())
                || !attempt.getOutRequestNo().equals(result.outRequestNo())) {
            markUnknown(attempt, reconcileToken);
            return QueryOutcome.UNCONFIRMED;
        }
        tx().executeWithoutResult(status -> {
            AfterSaleCase sale = cases.selectForUpdate(attempt.getCaseId());
            RefundAttempt current = refunds.selectForUpdate(attempt.getId());
            if (sale.getStatus() != AfterSaleStatus.REFUNDING
                    || !attempt.getRequestedAt().equals(current.getRequestedAt())
                    || (reconcileToken != null && refunds.ownsReconciliation(attempt.getId(), reconcileToken) != 1))
                return;
            LocalDateTime now = LocalDateTime.now(clock);
            if (refunds.resolve(attempt.getId(), RefundAttemptStatus.FAILED, now, null) == 1)
                audit.record(null, "REFUND_FAILED", sale.getId(), "渠道明确拒绝本次退款", now);
        });
        return QueryOutcome.SETTLED;
    }

    /** 核对原支付与退款金额后，在订单锁下只结算一次并同步评价、库存和搜索。 */
    private void settleSuccess(RefundContext context, RefundGateway.Result result, boolean fromQuery,
                               String reconcileToken, Long verifiedByAdmin, String verificationReason) {
        if (!context.payment().getOutTradeNo().equals(result.outTradeNo())
                || !context.payment().getAlipayTradeNo().equals(result.tradeNo())
                || result.amount() == null
                || result.amount().compareTo(context.attempt().getAmount()) != 0
                || ((fromQuery || result.outRequestNo() != null)
                    && !context.attempt().getOutRequestNo().equals(result.outRequestNo()))) {
            throw new BusinessException(503, "支付宝退款结果与本地记录不匹配");
        }
        tx().executeWithoutResult(status -> {
            RefundAttempt expected = context.attempt();
            AfterSaleCase found = access.requireCase(expected.getCaseId());
            promotions.lockSource(found.getOrderId());
            Order order = orderAccess.lock(found.getOrderId());
            AfterSaleCase sale = cases.selectForUpdate(expected.getCaseId());
            RefundAttempt current = refunds.selectForUpdate(expected.getId());
            if (reconcileToken != null && refunds.ownsReconciliation(expected.getId(), reconcileToken) != 1)
                throw new BusinessException(409, "退款核对租约已失效");
            if (current.getStatus() == RefundAttemptStatus.SUCCESS && sale.getStatus() == AfterSaleStatus.REFUNDED)
                return;
            if (!expected.getRequestedAt().equals(current.getRequestedAt())
                    || !expected.getOutRequestNo().equals(current.getOutRequestNo())
                    || !expected.getPaymentAttemptId().equals(current.getPaymentAttemptId())
                    || current.getAmount().compareTo(expected.getAmount()) != 0
                    || current.getAmount().compareTo(sale.getRefundAmount()) != 0)
                throw new BusinessException(409, "退款记录与原请求不一致");
            if (sale.getStatus() != AfterSaleStatus.REFUNDING || current.getStatus() == RefundAttemptStatus.SUCCESS)
                throw new BusinessException(409, "退款状态冲突");
            LocalDateTime now = LocalDateTime.now(clock);
            int resolved = verifiedByAdmin != null && current.getStatus() == RefundAttemptStatus.FAILED
                    ? refunds.resolveVerifiedFailure(current.getId(), now)
                    : refunds.resolve(current.getId(), RefundAttemptStatus.SUCCESS, now, null);
            if (resolved != 1 || cases.markRefunded(sale.getId(), now) != 1)
                throw new BusinessException(409, "退款状态冲突");
            completion.complete(order, sale);
            if (verifiedByAdmin != null)
                audit.record(verifiedByAdmin, "REFUND_ADMIN_VERIFIED", sale.getId(), verificationReason, now);
            audit.record(null, "REFUND_SUCCEEDED", sale.getId(),
                    "LOCAL_SIMULATION".equals(context.payment().getChannel())
                            ? "模拟退款成功（不退真实资金）" : "支付宝退款成功", now);
            BusinessEventLog.committed("aftersale", "refund_succeeded", "refund", current.getId());
        });
    }

    private void markUnknown(RefundAttempt expected, String reconcileToken) {
        tx().executeWithoutResult(status -> {
            Long id = expected.getId();
            RefundAttempt current = refunds.selectForUpdate(id);
            if (current == null || !current.getRequestedAt().equals(expected.getRequestedAt()))
                return;
            if (reconcileToken != null && refunds.ownsReconciliation(id, reconcileToken) != 1)
                return;
            refunds.markUnknown(id);
            refunds.markChecked(id, LocalDateTime.now(clock));
        });
    }

    /** 分批领取未决退款并向渠道对账；限制单轮数量和耗时，异常留待下轮。 */
    void reconcileUnknown() {
        // UNKNOWN 表示结果未确认，不能据此再次生成退款单或判定失败。
        if (!gateway.configured())
            return;
        LocalDateTime before = LocalDateTime.now(clock).minusSeconds(10);
        long started = System.nanoTime();
        int processed = 0;
        int failed = 0;
        for (Long id : refunds.unresolvedIds(before, 50)) {
            // A slow channel response must not turn this scan into an unbounded batch.
            if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= scanBudgetMillis)
                break;
            String token = UUID.randomUUID().toString();
            if (refunds.claimReconciliation(id, token, before, RECONCILE_CLAIM_LEASE.toSeconds()) != 1)
                continue;
            processed++;
            try {
                reconcileClaimed(id, token);
            } catch (RuntimeException e) {
                failed++;
                log.warn("退款自动核对失败，attemptId={}", id, e);
                refunds.markCheckedClaimed(id, token, LocalDateTime.now(clock));
            } finally {
                refunds.releaseReconciliation(id, token);
            }
        }
        log.info("退款核对扫描 processed={} failed={} durationMs={} oldestPendingSeconds={}", processed, failed,
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                refunds.oldestUnresolvedSeconds(before, LocalDateTime.now(clock)));
    }

    private void reconcileClaimed(Long id, String token) {
        RefundAttempt attempt = refunds.selectById(id);
        if (attempt == null || attempt.getStatus() == RefundAttemptStatus.SUCCESS)
            return;
        AfterSaleCase sale = cases.selectById(attempt.getCaseId());
        if (sale == null || sale.getStatus() != AfterSaleStatus.REFUNDING)
            return;
        PaymentAttempt paid = orderAccess.paidAttempt(orderAccess.find(sale.getOrderId()));
        queryAndSettle(existing(sale, attempt, paid), token);
    }

    /** 为售后状态迁移建立短事务，外部退款调用在事务之外执行。 */
    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    private record RefundContext(RefundAttempt attempt, PaymentAttempt payment, boolean newAttempt) {
    }
}
