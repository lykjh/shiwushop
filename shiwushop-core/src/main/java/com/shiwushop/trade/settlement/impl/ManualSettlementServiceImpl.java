package com.shiwushop.trade.settlement.impl;

import com.shiwushop.common.BusinessException;
import com.shiwushop.merchant.service.ShopService;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.settlement.impl.SettlementCalculation.Quote;
import com.shiwushop.trade.settlement.ManualSettlementService;
import com.shiwushop.trade.settlement.dto.SettlementRequests;
import com.shiwushop.trade.settlement.mapper.ManualSettlementMapper;
import com.shiwushop.trade.settlement.vo.SettlementView;
import com.shiwushop.user.service.AccountAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import static com.shiwushop.trade.settlement.impl.SettlementDigest.hash;

@Service
@RequiredArgsConstructor
public class ManualSettlementServiceImpl implements ManualSettlementService {
    /** 人工结算计算使用的零金额，单位为元，保留两位小数。 */
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    /** 读写人工结算单、明细、状态和调整记录。 */
    private final ManualSettlementMapper settlements;
    private final SettlementSources sources;
    /** 处理店铺的公开读取、管理及归属变更。 */
    private final ShopService shops;
    /** 账号状态、角色检查和经营者资格。 */
    private final AccountAccess accounts;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SettlementView.Candidates candidates(long adminId, long shopId, Long afterId, int size) {
        accounts.requireAdmin(adminId);
        if (shops.findById(shopId) == null)
            throw new BusinessException(404, "店铺不存在");
        return sources.candidates(shopId, afterId, pageSize(size));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public SettlementView.Page adminList(long adminId, Long shopId, Long afterId, int size) {
        accounts.requireAdmin(adminId);
        return page(shopId, null, afterId, size);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public SettlementView.Page merchantList(long userId, Long afterId, int size) {
        accounts.requireActive(userId);
        return page(null, userId, afterId, size);
    }

    private SettlementView.Page page(Long shopId, Long payeeId, Long afterId, int size) {
        int limit = pageSize(size);
        var rows = settlements.summaries(shopId, payeeId, afterId, limit + 1);
        if (rows.size() <= limit)
            return new SettlementView.Page(rows, null);
        return new SettlementView.Page(rows.subList(0, limit), rows.get(limit - 1).id());
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail adminDetail(long adminId, long id) {
        accounts.requireAdmin(adminId);
        var head = requireHead(id, true);
        if ("PAID".equals(head.status()))
            syncRefunds(id, adminId);
        return view(id);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail merchantDetail(long userId, long id) {
        accounts.requireActive(userId);
        var head = settlements.head(id, false);
        if (head == null || head.payeeUserId() != userId)
            throw new BusinessException(404, "结算单不存在");
        return view(id);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail create(long adminId, SettlementRequests.Create request) {
        accounts.requireAdmin(adminId);
        Map<Long, String> evidence = new TreeMap<>();
        for (var line : request.orders()) {
            if (evidence.put(line.orderId(), line.ownershipEvidence().trim()) != null)
                throw new BusinessException(400, "结算订单重复");
        }
        var parts = new ArrayList<String>();
        parts.add(request.shopId().toString());
        parts.add(request.payeeUserId().toString());
        for (var entry : evidence.entrySet()) {
            parts.add(entry.getKey().toString());
            parts.add(entry.getValue());
        }
        byte[] requestHash = hash(parts);
        var previous = settlements.byRequest(adminId, request.requestKey());
        if (previous != null)
            return repeatCreate(previous, requestHash);
        accounts.requireShopOwner(request.payeeUserId(), "收款主体不存在");
        if (shops.lockById(request.shopId()) == null)
            throw new BusinessException(404, "店铺不存在");
        long id = settlements.reserveRequest(request.shopId(), request.payeeUserId(), adminId,
                request.requestKey(), requestHash);
        var head = requireHead(id, true);
        if (!Arrays.equals(head.requestHash(), requestHash))
            throw new BusinessException(409, "结算请求键内容冲突");
        if (!settlements.lines(id).isEmpty())
            return view(id);

        List<Order> locked = new ArrayList<>();
        for (Long orderId : evidence.keySet()) {
            Order order = sources.lockOrder(orderId);
            if (order == null || !request.shopId().equals(order.getShopId()))
                throw new BusinessException(404, "订单不属于该店铺");
            locked.add(order);
        }
        var active = settlements.activeOrders(evidence.keySet());
        if (!active.isEmpty()) {
            long first = active.stream().min(Long::compare).orElseThrow();
            throw new BusinessException(409, "订单 " + first + " 已纳入结算单，请刷新候选订单");
        }
        var quotes = sources.quotes(locked, evidence);
        BigDecimal amount = ZERO;
        for (Order order : locked) {
            Quote quote = quotes.get(order.getId());
            if (!"PAYABLE".equals(quote.candidate().state()))
                throw new BusinessException(409, "订单暂不可结算：" + quote.candidate().missingFacts());
            settlements.addLine(id, order.getId(), order.getShopOwnerUserIdAtOrder(),
                    evidence.get(order.getId()), quote.cashPaid(), quote.cashRefunded(), quote.subsidy(),
                    quote.reversal(), quote.cost(), quote.costReversal(), quote.candidate().payableAmount(),
                    quote.sourceHash(), jsonIds(quote.includedRefunds()));
            amount = amount.add(quote.candidate().payableAmount());
        }
        settlements.amount(id, amount);
        settlements.audit(adminId, "MANUAL_SETTLEMENT_CREATED", id, "人工结算单已生成，待审核",
                LocalDateTime.now(businessClock));
        return view(id);
    }

    private SettlementView.Detail repeatCreate(ManualSettlementMapper.Head previous, byte[] hash) {
        if (!Arrays.equals(previous.requestHash(), hash))
            throw new BusinessException(409, "结算请求键内容冲突");
        return view(previous.id());
    }

    private void revalidate(ManualSettlementMapper.Head head) {
        if (shops.lockById(head.shopId()) == null)
            throw new BusinessException(409, "结算店铺已不存在，请作废重建");
        accounts.requireShopOwner(head.payeeUserId(), "收款主体不存在");
        var lines = settlements.lines(head.id());
        List<Order> locked = new ArrayList<>();
        Map<Long, String> evidence = new HashMap<>();
        for (var line : lines) {
            Order order = sources.lockOrder(line.orderId());
            if (order == null || order.getShopId() != head.shopId())
                throw new BusinessException(409, "结算订单归属已变化，请作废重建");
            locked.add(order);
            evidence.put(line.orderId(), line.ownershipEvidence());
        }
        var quotes = sources.quotes(locked, evidence);
        BigDecimal amount = ZERO;
        for (var line : lines) {
            Quote current = quotes.get(line.orderId());
            if (!"PAYABLE".equals(current.candidate().state())
                    || !Arrays.equals(current.sourceHash(), line.sourceHash())
                    || current.candidate().payableAmount().compareTo(line.payableAmount()) != 0)
                throw new BusinessException(409, "结算来源或金额已变化，请作废重建");
            amount = amount.add(line.payableAmount());
        }
        if (amount.signum() <= 0 || amount.compareTo(head.amount()) != 0)
            throw new BusinessException(409, "结算总额已变化，请作废重建");
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail approve(long adminId, long id, SettlementRequests.Key request) {
        accounts.requireAdmin(adminId);
        var head = requireHead(id, true);
        if ("APPROVED".equals(head.status()) && request.requestKey().equals(head.approvalKey()))
            return view(id);
        if (!"DRAFT".equals(head.status()))
            throw new BusinessException(409, "结算单不能审核");
        revalidate(head);
        if (settlements.approve(id, adminId, request.requestKey(), LocalDateTime.now(businessClock)) != 1)
            throw new BusinessException(409, "结算单审核状态冲突");
        settlements.audit(adminId, "MANUAL_SETTLEMENT_APPROVED", id, "应付事实复核后通过审核",
                LocalDateTime.now(businessClock));
        return view(id);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail processing(long adminId, long id, SettlementRequests.Key request) {
        accounts.requireAdmin(adminId);
        var head = requireHead(id, true);
        if ("PROCESSING".equals(head.status()) && request.requestKey().equals(head.processingKey()))
            return view(id);
        if (!"APPROVED".equals(head.status()))
            throw new BusinessException(409, "结算单不能进入付款处理中");
        revalidate(head);
        if (settlements.processing(id, adminId, request.requestKey(), LocalDateTime.now(businessClock)) != 1)
            throw new BusinessException(409, "结算单付款状态冲突");
        settlements.audit(adminId, "MANUAL_SETTLEMENT_PROCESSING", id, "应付金额与收款主体已冻结",
                LocalDateTime.now(businessClock));
        return view(id);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail payment(long adminId, long id, SettlementRequests.Payment request) {
        accounts.requireAdmin(adminId);
        var head = requireHead(id, true);
        byte[] requestHash = hash(request.payeeUserId().toString(), request.actualAmount().setScale(2).toPlainString(),
                request.paidAt().toString(), request.method(), Objects.toString(request.externalReference()),
                Objects.toString(request.proofReference()));
        if ("PAID".equals(head.status()) && request.requestKey().equals(head.paymentKey())) {
            if (!Arrays.equals(head.paymentHash(), requestHash))
                throw new BusinessException(409, "付款登记请求键内容冲突");
            return view(id);
        }
        if (!"PROCESSING".equals(head.status()))
            throw new BusinessException(409, "结算单未进入付款处理中");
        if (request.payeeUserId() != head.payeeUserId())
            throw new BusinessException(409, "实际收款主体与冻结归属不一致");
        if (!hasText(request.externalReference()) && !hasText(request.proofReference()))
            throw new BusinessException(400, "须填写外部流水或有效付款凭证");
        if (request.paidAt().isAfter(LocalDateTime.now(businessClock)))
            throw new BusinessException(400, "付款时间不能晚于当前时间");
        if (settlements.paid(id, adminId, request.requestKey(), requestHash, request.actualAmount(),
                request.paidAt(), request.method().trim(), trim(request.externalReference()),
                trim(request.proofReference())) != 1)
            throw new BusinessException(409, "付款登记状态冲突");
        settlements.audit(adminId, "MANUAL_SETTLEMENT_PAID_RECORDED", id,
                "管理员登记线下付款，未核验渠道到账", LocalDateTime.now(businessClock));
        BigDecimal difference = request.actualAmount().subtract(head.amount());
        if (difference.signum() != 0)
            addAdjustment(id, null, null, "PAYMENT_DIFFERENCE", hash("PAYMENT_DIFFERENCE", difference.toPlainString()),
                    "AMOUNT", difference, null, null, null, null,
                    "实际付款额与冻结应付额不一致，待人工核对",
                    hasText(request.proofReference()) ? request.proofReference() : request.externalReference(), adminId);
        syncRefunds(id, adminId);
        return view(id);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail voidSettlement(long adminId, long id, SettlementRequests.Void request) {
        accounts.requireAdmin(adminId);
        var head = requireHead(id, true);
        if ("VOID".equals(head.status()) && request.requestKey().equals(head.voidKey())) {
            if (!request.reason().trim().equals(head.voidReason())
                    || !request.noPaymentEvidence().trim().equals(head.noPaymentEvidence()))
                throw new BusinessException(409, "作废请求键内容冲突");
            return view(id);
        }
        if ("PAID".equals(head.status()) || "VOID".equals(head.status()))
            throw new BusinessException(409, "已付款或已作废结算单不能再次作废");
        if (settlements.voidSettlement(id, adminId, request.requestKey(), request.reason().trim(),
                request.noPaymentEvidence().trim(), LocalDateTime.now(businessClock)) != 1)
            throw new BusinessException(409, "结算单作废状态冲突");
        settlements.releaseLines(id);
        settlements.audit(adminId, "MANUAL_SETTLEMENT_VOID", id,
                "已核实未实际付款后作废并释放订单占用", LocalDateTime.now(businessClock));
        return view(id);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail correction(long adminId, long id, SettlementRequests.Correction request) {
        accounts.requireAdmin(adminId);
        var head = requireHead(id, true);
        if (!"PAID".equals(head.status()))
            throw new BusinessException(409, "仅已登记付款单可追加更正");
        switch (request.kind()) {
            case "AMOUNT" -> {
                if (request.amountDelta() == null || request.amountDelta().signum() == 0
                        || request.proposedPayeeUserId() != null || hasText(request.replacementMethod())
                        || hasText(request.replacementExternalReference()) || hasText(request.replacementProofReference()))
                    throw new BusinessException(400, "金额调整内容无效");
            }
            case "PAYEE" -> {
                if (request.proposedPayeeUserId() == null || request.proposedPayeeUserId() == head.payeeUserId()
                        || request.amountDelta() != null || hasText(request.replacementMethod())
                        || hasText(request.replacementExternalReference()) || hasText(request.replacementProofReference()))
                    throw new BusinessException(400, "主体调整内容无效");
                accounts.requireShopOwner(request.proposedPayeeUserId(), "收款主体不存在");
            }
            case "EVIDENCE" -> {
                if (request.amountDelta() != null || request.proposedPayeeUserId() != null
                        || (!hasText(request.replacementMethod())
                        && !hasText(request.replacementExternalReference())
                        && !hasText(request.replacementProofReference())))
                    throw new BusinessException(400, "凭证更正内容无效");
            }
            default -> throw new BusinessException(400, "更正类型无效");
        }
        byte[] digest = hash(request.kind(), Objects.toString(request.amountDelta()),
                Objects.toString(request.proposedPayeeUserId()), Objects.toString(request.replacementMethod()),
                Objects.toString(request.replacementExternalReference()),
                Objects.toString(request.replacementProofReference()), request.reason(), request.evidenceReference());
        var previous = settlements.adjustmentByKey(id, request.requestKey());
        if (previous != null) {
            if (!Arrays.equals(previous.requestHash(), digest))
                throw new BusinessException(409, "更正请求键内容冲突");
            return view(id);
        }
        addAdjustment(id, null, null, request.requestKey(), digest, request.kind(),
                request.amountDelta() == null ? ZERO : request.amountDelta(), request.proposedPayeeUserId(),
                trim(request.replacementMethod()), trim(request.replacementExternalReference()),
                trim(request.replacementProofReference()), request.reason().trim(),
                request.evidenceReference().trim(), adminId);
        return view(id);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettlementView.Detail reviewAdjustment(long adminId, long id, long adjustmentId,
                                                   SettlementRequests.Review request) {
        accounts.requireAdmin(adminId);
        var head = requireHead(id, true);
        if (!"PAID".equals(head.status()))
            throw new BusinessException(409, "结算单尚未登记付款");
        var adjustment = settlements.adjustment(adjustmentId);
        if (adjustment == null || adjustment.settlementId() != id)
            throw new BusinessException(404, "调整记录不存在");
        if ("REVIEWED".equals(adjustment.status())) {
            if (!request.requestKey().equals(adjustment.reviewKey())
                    || !request.evidenceReference().trim().equals(adjustment.reviewEvidenceReference()))
                throw new BusinessException(409, "调整记录已核对");
            return view(id);
        }
        if (settlements.reviewAdjustment(adjustmentId, adminId, request.requestKey(),
                request.evidenceReference().trim(), LocalDateTime.now(businessClock)) != 1)
            throw new BusinessException(409, "调整记录核对状态冲突");
        settlements.audit(adminId, "MANUAL_SETTLEMENT_ADJUSTMENT_REVIEWED", id,
                "人工调整已核对，未自动执行资金抵扣", LocalDateTime.now(businessClock));
        return view(id);
    }

    private void syncRefunds(long settlementId, long adminId) {
        for (var refund : sources.pendingRefunds(settlementId)) {
            var sale = refund.sale();
            var share = refund.share();
            boolean complete = sale.unresolvedAttempts() == 0
                    && sale.requestedCash().compareTo(sale.successfulCash()) == 0
                    && SettlementCalculation.complete(sale, share);
            BigDecimal delta = complete ? sale.successfulCash().add(share.cashPlatform())
                    .add(share.costPlatform()).negate() : ZERO;
            String reason = complete ? "登记付款后出现来源退款，待人工处理"
                    : "登记付款后退款来源证据不完整，待人工核对";
            addAdjustment(settlementId, refund.lineId(), sale.id(), "REFUND:" + sale.id(),
                    hash("REFUND", Long.toString(sale.id())), "REFUND", delta, null,
                    null, null, null, reason, "AFTER_SALE:" + sale.id(), adminId);
        }
    }

    private void addAdjustment(long settlementId, Long lineId, Long caseId, String key, byte[] digest,
                               String kind, BigDecimal delta, Long payee, String method, String external,
                               String proof, String reason, String evidence, long adminId) {
        if (settlements.adjustmentByKey(settlementId, key) != null)
            return;
        settlements.addAdjustment(settlementId, lineId, caseId, key, digest, kind, delta, payee,
                method, external, proof, reason, evidence, adminId);
        settlements.audit(adminId, "MANUAL_SETTLEMENT_ADJUSTMENT_CREATED", settlementId,
                "新增人工待核对调整：" + kind, LocalDateTime.now(businessClock));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String trim(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private int pageSize(int size) {
        if (size < 1 || size > 50)
            throw new BusinessException(400, "分页大小须在 1 到 50 之间");
        return size;
    }

    private static String jsonIds(List<Long> ids) {
        return "[" + String.join(",", ids.stream().map(String::valueOf).toList()) + "]";
    }

    private ManualSettlementMapper.Head requireHead(long id, boolean lock) {
        var head = settlements.head(id, lock);
        if (head == null)
            throw new BusinessException(404, "结算单不存在");
        return head;
    }

    private SettlementView.Detail view(long id) {
        var h = requireHead(id, false);
        var lines = settlements.lines(id).stream().map(l -> new SettlementView.Line(l.id(), l.orderId(),
                l.ownerUserIdAtOrder(), l.ownershipEvidence(), l.cashPaid(), l.cashRefunded(),
                l.platformSubsidy(), l.platformReversal(), l.costPlatform(), l.costReversal(),
                l.payableAmount())).toList();
        var adjustments = settlements.adjustments(id).stream().map(a -> new SettlementView.Adjustment(a.id(),
                a.lineId(), a.sourceCaseId(), a.kind(), a.amountDelta(), a.proposedPayeeUserId(),
                a.status(), a.reason(), a.evidenceReference(), a.createdAt(), a.reviewedAt(),
                a.reviewEvidenceReference(), a.replacementMethod(), a.replacementExternalReference(),
                a.replacementProofReference())).toList();
        return new SettlementView.Detail(h.id(), h.shopId(), h.payeeUserId(), h.status(), h.amount(),
                h.paidAmount(), h.paidAt(), h.paymentMethod(), h.externalReference(), h.proofReference(),
                h.createdAt(), lines, adjustments, settlements.audit(id));
    }
}
