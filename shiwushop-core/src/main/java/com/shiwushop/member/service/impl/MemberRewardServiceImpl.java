package com.shiwushop.member.service.impl;

import com.shiwushop.member.MemberSettings;
import com.shiwushop.member.dto.RewardLine;
import com.shiwushop.member.mapper.MemberMapper;
import com.shiwushop.member.mapper.MemberMapper.InitialTask;
import com.shiwushop.member.model.*;
import com.shiwushop.member.service.MemberRewardService;
import com.shiwushop.member.service.MemberAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 订单锁之后取得账户锁；积分批次、账本、成长历史及任务随调用方事务共同提交。 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class MemberRewardServiceImpl implements MemberRewardService {
    /** 持久化会员账户、等级历史、成长账本、积分批次和奖励任务。 */
    private final MemberMapper mapper;
    /** 提供会员功能开关和奖励开始时间。 */
    private final MemberSettings settings;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;
    /** 查询和初始化会员账户，提供等级、成长值与积分明细。 */
    private final MemberAccountService accounts;
    /** 入账、退款和过期共用一处账本写入。 */
    private final MemberPointLedger points;
    /** 登记成长值变化并按余额调整会员等级。 */
    private final MemberGrowthLedger growth;

    @Override
    public String prepareOrder(Long userId) {
        return settings.enabled() ? accounts.initializeAndLock(userId).getLevelCode() : null;
    }

    @Override
    public void orderCreated(Long userId, Long ownerAtOrder, LocalDateTime createdAt, List<RewardLine> lines) {
        if (!settings.enabled())
            return;
        Objects.requireNonNull(ownerAtOrder, "新订单必须有店主快照");
        // 自店购买按下单时店主快照排除，之后转店不能改变旧订单权益资格。
        String orderReason = null;
        if (createdAt.isBefore(settings.rewardStartAt()))
            orderReason = "LEGACY_ORDER";
        else if (userId.equals(ownerAtOrder))
            orderReason = "SELF_SHOP_OWNER";

        var tasks = new ArrayList<InitialTask>(lines.size() * 2);
        for (var line : lines) {
            String reason = orderReason;
            if (reason == null && line.paidAmount().signum() == 0)
                reason = "NON_CASH_ITEM";
            tasks.add(new InitialTask(line.orderItemId(), "POINTS", reason == null ? "WAIT_PAYMENT" : "EXCLUDED", reason));
            tasks.add(new InitialTask(line.orderItemId(), "GROWTH", reason == null ? "WAIT_RECEIPT" : "EXCLUDED", reason));
        }
        if (!tasks.isEmpty() && mapper.insertTasks(userId, tasks, createdAt) != tasks.size())
            throw new IllegalStateException("会员奖励任务写入不完整");
    }

    @Override
    public void paymentConfirmed(Long userId, Long orderId, LocalDateTime paidAt, List<RewardLine> lines) {
        if (!settings.enabled())
            return;
        MemberAccount account = accounts.initializeAndLock(userId);
        LocalDateTime now = LocalDateTime.now(businessClock);
        var tasks = lockTasks(lines, "POINTS");
        var issued = tasks.values().stream().filter(task -> "APPLIED".equals(task.status()))
                .map(task -> "ORDER_POINTS:" + task.orderItemId()).toList();
        var lots = lockLots(issued);
        for (RewardLine line : lines) {
            MemberRewardTask task = tasks.get(line.orderItemId());
            // 历史订单没有会员任务，不能因补偿扫描追溯发放。
            if (task == null || "EXCLUDED".equals(task.status()))
                continue;
            MemberPointLot lot = "APPLIED".equals(task.status()) ? lots.get("ORDER_POINTS:" + line.orderItemId())
                    : earnPoints(account, orderId, line, task.id(), paidAt, now);
            // 漏发补偿与已确认退款在同一个订单锁及事务中完成，不暴露临时可用窗口。
            reversePoints(account, orderId, null, line, lot, now);
        }
    }

    private Map<Long, MemberRewardTask> lockTasks(List<RewardLine> lines, String kind) {
        return lines.isEmpty() ? Map.of() : mapper.lockTasks(lines.stream().map(RewardLine::orderItemId).toList(), kind);
    }

    private Map<String, MemberPointLot> lockLots(List<String> keys) {
        return keys.isEmpty() ? Map.of() : mapper.lockRewardLots(keys);
    }

    private MemberPointLot earnPoints(MemberAccount account, Long orderId, RewardLine line, Long taskId,
                                     LocalDateTime paidAt, LocalDateTime now) {
        long units = MemberRewardPolicy.pointUnits(line.paidAmount());
        if (units <= 0)
            throw new IllegalStateException("现金权益任务必须有正实付金额");
        MemberPointLot lot = new MemberPointLot();
        lot.setUserId(account.getUserId());
        lot.setOrderItemId(line.orderItemId());
        lot.setSourceKey("ORDER_POINTS:" + line.orderItemId());
        lot.setIssuedUnits(units);
        // 后续入账先抵偿退款欠额，剩余部分才能成为可用积分。
        long offset = Math.min(units, account.getPointDebtUnits());
        lot.setDebtOffsetUnits(offset);
        lot.setAvailableUnits(units - offset);
        lot.setEarnedAt(now);
        lot.setExpiresAt(MemberRewardPolicy.pointsExpireAt(now));
        lot.setStatus(lot.getAvailableUnits() == 0 ? "EXHAUSTED" : "ACTIVE");
        mapper.insertLot(lot);
        MemberPointEntry entry = points.change(account, "EARN", lot.getSourceKey(), orderId, null,
                units - offset, -offset);
        if (units > offset)
            mapper.allocate(entry.getId(), lot.getId(), "EARN", units - offset);
        if (offset > 0)
            points.allocateDebtOffset(account.getUserId(), entry.getId(), lot.getId(), offset,
                    Math.addExact(account.getPointDebtUnits(), offset));
        mapper.applied(taskId, paidAt, BigDecimal.ZERO, units);
        return lot;
    }

    @Override
    public void receiptConfirmed(Long orderId, LocalDateTime confirmedAt) {
        if (settings.enabled())
            mapper.receipt(orderId);
    }

    @Override
    public void growthDue(Long userId, Long orderId, LocalDateTime confirmedAt,
                          boolean unresolvedAfterSale, List<RewardLine> lines) {
        if (!settings.enabled())
            return;
        LocalDateTime now = LocalDateTime.now(businessClock);
        if (confirmedAt == null || now.isBefore(MemberRewardPolicy.growthEligibleAt(confirmedAt)))
            return;
        MemberAccount account = accounts.initializeAndLock(userId);
        var tasks = lockTasks(lines, "GROWTH");
        var pending = lines.stream().filter(line -> {
            var task = tasks.get(line.orderItemId());
            return task != null && !"APPLIED".equals(task.status()) && !"EXCLUDED".equals(task.status());
        }).toList();
        if (pending.isEmpty())
            return;
        if (unresolvedAfterSale) {
            var ids = pending.stream().map(line -> tasks.get(line.orderItemId()).id()).toList();
            mapper.waitAfterSale(ids, now.plusMinutes(1));
            return;
        }
        var excluded = new ArrayList<Long>();
        var credited = new ArrayList<Long>();
        var entries = new ArrayList<MemberGrowthEntry>();
        for (RewardLine line : pending) {
            Long taskId = tasks.get(line.orderItemId()).id();
            BigDecimal retained = line.retainedAmount();
            if (retained.signum() == 0) {
                excluded.add(taskId);
                continue;
            }
            if (retained.signum() < 0)
                throw new IllegalStateException("已退款超过原项实付");
            credited.add(taskId);
            entries.add(growthEntry(userId, line.orderItemId(), null, null, "EARN",
                    "ORDER_GROWTH:" + line.orderItemId(), retained));
        }
        if (!excluded.isEmpty() && mapper.excludeRefund(excluded) != excluded.size())
            throw new IllegalStateException("成长任务排除不完整");
        growth.record(account, entries, now);
        if (!credited.isEmpty() && mapper.applyGrowth(credited, MemberRewardPolicy.growthEligibleAt(confirmedAt)) != credited.size())
            throw new IllegalStateException("成长任务入账不完整");
    }

    @Override
    public void refundConfirmed(Long userId, Long orderId, Long caseId, List<RewardLine> lines) {
        if (!settings.enabled())
            return;
        MemberAccount account = accounts.initializeAndLock(userId);
        LocalDateTime now = LocalDateTime.now(businessClock);
        var lots = lockLots(lines.stream().map(line -> "ORDER_POINTS:" + line.orderItemId()).toList());
        for (RewardLine line : lines)
            reversePoints(account, orderId, caseId, line, lots.get("ORDER_POINTS:" + line.orderItemId()), now);

        var refunded = lines.stream().filter(line -> line.refundedAmount().signum() > 0).toList();
        if (refunded.isEmpty())
            return;
        var sources = mapper.lockGrowthSources(refunded.stream().map(RewardLine::orderItemId).toList(), caseId);
        var entries = new ArrayList<MemberGrowthEntry>();
        for (RewardLine line : refunded) {
            var source = sources.get(line.orderItemId());
            if (source == null)
                continue;
            BigDecimal reverse = MemberRewardPolicy.additionalGrowthReversal(source.earned(),
                    line.retainedAmount(), source.reversed());
            if (reverse.signum() > 0)
                entries.add(growthEntry(userId, line.orderItemId(), caseId, source.sourceId(), "REFUND",
                        "REFUND_GROWTH:" + caseId + ":" + line.orderItemId(), reverse.negate()));
        }
        growth.record(account, entries, now);
    }

    private void reversePoints(MemberAccount account, Long orderId, Long caseId, RewardLine line,
                               MemberPointLot lot, LocalDateTime now) {
        if (lot == null)
            return;
        points.expire(account, lot, orderId, now);
        long refunded = MemberRewardPolicy.pointUnits(line.refundedAmount());
        // 已到期回收的积分不再次形成退款欠额，重复回调只处理累计新增差额。
        long reverse = Math.max(0, refunded - lot.getReversedUnits() - lot.getExpiredUnits());
        if (reverse == 0)
            return;
        if (refunded > lot.getIssuedUnits())
            throw new IllegalStateException("退款积分超过原发放");
        String key = caseId == null ? "RECOVER_REFUND_POINTS:" + line.orderItemId() + ":" + refunded
                : "REFUND_POINTS:" + caseId + ":" + line.orderItemId();
        if (mapper.pointEntryId(key) != null)
            return;
        long available = Math.min(reverse, lot.getAvailableUnits());
        // 已花掉的来源积分不能直接扣回可用余额，记录欠额等待以后入账抵偿。
        long debt = reverse - available;
        if (debt > lot.getSpentUnits() + lot.getDebtOffsetUnits())
            throw new IllegalStateException("来源积分仍被占用，须先核对兑换占用");
        long spent = Math.min(debt, lot.getSpentUnits());
        long reopened = debt - spent;
        long spentBefore = lot.getSpentUnits();
        long offsetBefore = lot.getDebtOffsetUnits();
        lot.setAvailableUnits(lot.getAvailableUnits() - available);
        lot.setSpentUnits(lot.getSpentUnits() - spent);
        lot.setDebtOffsetUnits(lot.getDebtOffsetUnits() - reopened);
        lot.setReversedUnits(lot.getReversedUnits() + reverse);
        if (lot.getAvailableUnits() == 0 && lot.getHeldUnits() == 0 && !"EXPIRED".equals(lot.getStatus()))
            lot.setStatus("EXHAUSTED");
        mapper.updateLot(lot);
        MemberPointEntry entry = points.change(account, "REFUND_REVERSE", key, orderId, caseId, -available, debt);
        mapper.allocate(entry.getId(), lot.getId(), "REVERSE", reverse);
        if (spent > 0)
            points.allocateDebtCreate(entry.getId(), lot.getId(), spent, spentBefore);
        if (reopened > 0)
            points.reverseDebtOffsets(entry.getId(), lot.getId(), reopened, offsetBefore);
    }

    private MemberGrowthEntry growthEntry(Long userId, Long itemId, Long caseId, Long sourceId,
                                          String kind, String key, BigDecimal delta) {
        MemberGrowthEntry entry = new MemberGrowthEntry();
        entry.setUserId(userId);
        entry.setOrderItemId(itemId);
        entry.setAfterSaleCaseId(caseId);
        entry.setSourceEntryId(sourceId);
        entry.setEventKind(kind);
        entry.setOperationKey(key);
        entry.setDeltaAmount(delta);
        return entry;
    }
}
