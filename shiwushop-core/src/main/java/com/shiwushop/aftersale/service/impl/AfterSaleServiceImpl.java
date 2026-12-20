package com.shiwushop.aftersale.service.impl;

import com.shiwushop.marketing.service.MarketingOrderSettlement;

import com.shiwushop.aftersale.dto.AfterSaleCreateDTO;
import com.shiwushop.aftersale.dto.AfterSaleReviewDTO;
import com.shiwushop.aftersale.dto.AdminRefundReconcileDTO;
import com.shiwushop.aftersale.dto.ReturnReceiptDTO;
import com.shiwushop.aftersale.dto.ReturnShipmentDTO;
import com.shiwushop.aftersale.vo.AfterSaleVO;
import com.shiwushop.aftersale.vo.AfterSaleSliceVO;
import com.shiwushop.aftersale.vo.AfterSaleTimelineVO;
import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.common.pagination.PageSpec;
import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.aftersale.entity.AfterSaleItem;
import com.shiwushop.aftersale.entity.ReturnDestinationRecord;
import com.shiwushop.aftersale.mapper.ReturnDestinationMapper;
import com.shiwushop.merchant.vo.shop.ReturnDestinationSnapshot;
import com.shiwushop.merchant.service.ShopReturnProfileService;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.aftersale.entity.shipment.ReturnShipment;
import com.shiwushop.trade.service.OrderReversalService;
import com.shiwushop.aftersale.entity.status.AfterSaleStatus;
import com.shiwushop.aftersale.entity.status.AfterSaleType;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.aftersale.mapper.AfterSaleAuditMapper;
import com.shiwushop.aftersale.mapper.AfterSaleCaseMapper;
import com.shiwushop.aftersale.mapper.AfterSaleItemMapper;
import com.shiwushop.aftersale.mapper.refund.RefundAttemptMapper;
import com.shiwushop.aftersale.mapper.shipment.ReturnShipmentMapper;
import com.shiwushop.aftersale.service.AfterSaleService;
import com.shiwushop.aftersale.service.AfterSaleTimeoutService;
import lombok.RequiredArgsConstructor;
import com.shiwushop.trade.service.AfterSaleOrderService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AfterSaleServiceImpl implements AfterSaleService, OrderReversalService {
    /** 确认收货后允许申请售后的期限，单位为天。 */

    private final AfterSaleCaseMapper cases;
    private final AfterSaleViews views;
    private final AfterSaleTimeoutService timeouts;
    private final ReturnDestinationMapper destinations;
    private final ShopReturnProfileService returnProfiles;
    private final AfterSaleItemMapper items;
    private final ReturnShipmentMapper returns;
    private final RefundAttemptMapper refunds;
    private final AfterSaleAuditMapper audit;
    private final MerchantShopAccess merchantAccess;
    private final AccountAccess accountAccess;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final AfterSaleOrderService orderAccess;
    private final AfterSaleLines refundLines;
    private final MarketingOrderSettlement promotions;
    private final AfterSaleAccess access;
    private final RefundWorkflow refundWorkflow;
    private final RefundCompletion completion;

    /** 校验售后明细与请求键，在订单锁下计算可退件数和金额后创建申请。 */
    @Override
    public AfterSaleVO create(Long buyerId, Long orderId, String requestKey, AfterSaleCreateDTO request) {
        accountAccess.checkActive(buyerId);
        AfterSaleType type = AfterSaleType.valueOf(request.type());
        var transaction = tx();
        // 等到订单锁后，幂等记录和已占用件数必须读到上一事务的提交结果。
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        Long caseId = transaction.execute(status -> createLocked(buyerId, orderId, requestKey, type, request.reason(), request.items()));
        return view(caseId);
    }

    /** 锁订单后计算已占用的件数和金额，避免并发申请超过可退余额。 */
    private Long createLocked(Long buyerId, Long orderId, String requestKey, AfterSaleType type, String reason,
                              List<AfterSaleCreateDTO.Item> requestedItems) {
        promotions.lockSource(orderId);
        Order order = orderAccess.lock(orderId);
        if (order == null || !buyerId.equals(order.getUserId()))
            throw new BusinessException(404, "订单不存在");
        AfterSaleCase previous = cases.selectByRequestKey(orderId, requestKey);
        if (previous != null) {
            if (previous.getType() != type || !previous.getReason().equals(reason)
                    || !refundLines.matches(previous.getId(), requestedItems))
                throw new BusinessException(409, "幂等键对应的申请内容不同");
            return previous.getId();
        }
        if (order.getStatus() != OrderStatus.PAID)
            throw new BusinessException(409, "订单尚未付款");
        LocalDateTime now = LocalDateTime.now(clock);
        var lines = refundLines.requested(order, requestedItems, type, now);
        var amount = lines.stream().map(AfterSaleItem::getRefundAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paidAmount = "CASH".equals(order.getSettlementKind())
                ? orderAccess.paidAttempt(order).getAmount() : BigDecimal.ZERO;
        if (items.reservedAmount(orderId).add(amount).compareTo(paidAmount) > 0)
            throw new BusinessException(409, "退款金额超过已支付金额");
        AfterSaleCase sale = new AfterSaleCase();
        sale.setOrderId(orderId);
        sale.setRequestKey(requestKey);
        sale.setType(type);
        sale.setStatus(AfterSaleStatus.REQUESTED);
        sale.setReason(reason);
        sale.setRefundAmount(amount);
        if (amount.signum() == 0)
            sale.setCaseOrigin("POINTS".equals(order.getSettlementKind()) ? "POINTS" : "ZERO_CASH");
        sale.setRequestedAt(now);
        cases.insert(sale);
        refundLines.save(sale.getId(), lines);
        timeouts.onStageChanged(sale.getId());
        audit.record(buyerId, "AFTER_SALE_REQUESTED", sale.getId(), "买家申请售后", now);
        BusinessEventLog.committed("aftersale", "after_sale_requested", "after_sale", sale.getId());
        return sale.getId();
    }

    /** 只列出买家所属订单的售后申请，按 ID 游标分页。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AfterSaleSliceVO buyerList(Long buyerId, Long orderId, Long beforeId, int size) {
        access.buyerOrder(buyerId, orderId);
        int limit = PageSpec.of(1, size).size();
        return views.page(cases.selectBuyerPage(orderId, cursor(beforeId), limit + 1), limit);
    }

    /** 核对店铺归属后按状态和游标列出本店售后申请。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AfterSaleSliceVO merchantList(Long merchantId, Long shopId, Long beforeId,
                                         String status, int size) {
        merchantAccess.requireOwned(merchantId, shopId, "店铺不存在");
        int limit = PageSpec.of(1, size).size();
        AfterSaleStatus filter = status == null || status.isBlank() ? null : status(status);
        return views.page(cases.selectMerchantPage(shopId, cursor(beforeId), filter, limit + 1), limit);
    }

    /** 校验售后分页游标；首页使用最大 ID 作为起点。 */
    private static Long cursor(Long beforeId) {
        return beforeId == null ? Long.MAX_VALUE : beforeId;
    }

    /** 解析售后状态筛选值，非法枚举返回参数错误。 */
    private static AfterSaleStatus status(String value) {
        try {
            return AfterSaleStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(400, "售后状态无效");
        }
    }

    /** 仅允许订单买家读取对应售后详情。 */
    @Override
    public AfterSaleVO buyerDetail(Long buyerId, Long caseId) {
        return views.detail(buyerCase(buyerId, caseId));
    }

    private AfterSaleCase buyerCase(Long buyerId, Long caseId) {
        AfterSaleCase sale = access.requireCase(caseId);
        access.buyerOrder(buyerId, sale.getOrderId());
        return sale;
    }

    /** 管理员可读取售后详情与历史退货目的地。 */
    @Override
    public AfterSaleVO adminDetail(Long adminId, Long caseId) {
        accountAccess.requireAdmin(adminId);
        return view(caseId);
    }

    @Override
    public FailedRefundPage failedRefunds(Long adminId, Long beforeCaseId, int size) {
        accountAccess.requireAdmin(adminId);
        int limit = PageSpec.of(1, size).size();
        var ids = refunds.failedCaseIds(beforeCaseId == null ? Long.MAX_VALUE : beforeCaseId, limit + 1);
        boolean more = ids.size() > limit;
        var page = List.copyOf(more ? ids.subList(0, limit) : ids);
        return new FailedRefundPage(page, more, more ? page.getLast() : null);
    }

    @Override
    public AfterSaleVO reconcileRefund(Long adminId, Long caseId, AdminRefundReconcileDTO request) {
        accountAccess.requireAdmin(adminId);
        refundWorkflow.reconcileRefund(adminId, caseId, request);
        return view(caseId);
    }

    /** 仅允许所属店主读取对应售后详情。 */
    @Override
    public AfterSaleVO merchantDetail(Long merchantId, Long shopId, Long caseId) {
        return views.detail(merchantCase(merchantId, shopId, caseId));
    }

    private AfterSaleCase merchantCase(Long merchantId, Long shopId, Long caseId) {
        AfterSaleCase sale = access.requireCase(caseId);
        access.merchantOrder(merchantId, shopId, sale.getOrderId());
        return sale;
    }

    /** 复用归属校验，时间线只需售后状态和公开事件，无需读取或解密退货地址。 */
    @Override
    public AfterSaleTimelineVO buyerTimeline(Long buyerId, Long caseId, Long beforeId, int size) {
        return timeline(caseId, beforeId, size, buyerCase(buyerId, caseId).getStatus().name());
    }

    /** 店主与买家共用相同公开事件集，平台内部审计不进入查询。 */
    @Override
    public AfterSaleTimelineVO merchantTimeline(Long merchantId, Long shopId, Long caseId,
                                                 Long beforeId, int size) {
        return timeline(caseId, beforeId, size, merchantCase(merchantId, shopId, caseId).getStatus().name());
    }

    private AfterSaleTimelineVO timeline(Long caseId, Long beforeId, int size, String status) {
        int limit = PageSpec.of(1, size).size();
        var events = audit.publicEvents(caseId, cursor(beforeId), limit + 1);
        var page = events.stream().limit(limit).toList();
        return new AfterSaleTimelineVO(status, page, events.size() > limit ? page.getLast().id() : null);
    }

    /** 店主审核申请并推进售后状态；退货退款先等待寄回，退款申请进入退款中。 */
    @Override
    public AfterSaleVO review(Long merchantId, Long shopId, Long caseId, AfterSaleReviewDTO request) {
        String reviewReason = request.reason() == null || request.reason().isEmpty() ? null : request.reason();
        tx().executeWithoutResult(status -> {
            AfterSaleCase found = access.requireCase(caseId);
            access.merchantOrderForUpdate(merchantId, shopId, found.getOrderId());
            promotions.lockSource(found.getOrderId());
            orderAccess.lock(found.getOrderId());
            AfterSaleCase sale = cases.selectForUpdate(caseId);
            if (sale.getStatus() != AfterSaleStatus.REQUESTED)
                throw new BusinessException(409, "售后申请已审核");
            AfterSaleStatus next = request.approved()
                    ? sale.getType() == AfterSaleType.RETURN_REFUND
                      ? AfterSaleStatus.WAITING_RETURN : AfterSaleStatus.REFUNDING
                    : AfterSaleStatus.REJECTED;
            if (request.approved() && sale.getType() == AfterSaleType.RETURN_REFUND) {
                ReturnDestinationSnapshot snapshot = returnProfiles.snapshotForReturn(shopId);
                ReturnDestinationRecord destination = new ReturnDestinationRecord();
                destination.setCaseId(caseId);
                destination.setShopId(snapshot.shopId());
                destination.setKeyVersion(snapshot.keyVersion());
                destination.setConsigneeCiphertext(snapshot.consigneeCiphertext());
                destination.setPhoneCiphertext(snapshot.phoneCiphertext());
                destination.setProvince(snapshot.province());
                destination.setCity(snapshot.city());
                destination.setDistrict(snapshot.district());
                destination.setDetailCiphertext(snapshot.detailCiphertext());
                destinations.insert(destination);
            }
            LocalDateTime now = LocalDateTime.now(clock);
            if (cases.review(caseId, next, merchantId, reviewReason, now,
                    request.approved() ? null : now) != 1)
                throw new BusinessException(409, "审核状态冲突");
            timeouts.onStageChanged(caseId);
            audit.record(merchantId, request.approved() ? "AFTER_SALE_APPROVED" : "AFTER_SALE_REJECTED",
                    caseId, "商家审核售后", now);
            BusinessEventLog.committed("aftersale", request.approved() ? "after_sale_approved" : "after_sale_rejected",
                    "after_sale", caseId);
        });
        return view(caseId);
    }

    /** 买家撤销未寄回或发起退款的申请；订单和售后锁保护预留释放及状态变更。 */
    @Override
    public AfterSaleVO withdraw(Long buyerId, Long caseId) {
        tx().executeWithoutResult(status -> {
            AfterSaleCase found = access.requireCase(caseId);
            access.buyerOrder(buyerId, found.getOrderId());
            promotions.lockSource(found.getOrderId());
            orderAccess.lock(found.getOrderId());
            AfterSaleCase sale = cases.selectForUpdate(caseId);
            if (sale.getStatus() == AfterSaleStatus.CLOSED)
                return;
            if ((sale.getStatus() != AfterSaleStatus.REQUESTED && sale.getStatus() != AfterSaleStatus.WAITING_RETURN)
                    || returns.selectByCaseId(caseId) != null || refunds.selectLatest(caseId) != null)
                throw new BusinessException(409, "当前不能撤销售后申请");
            LocalDateTime now = LocalDateTime.now(clock);
            if (cases.withdraw(caseId, sale.getStatus(), now) != 1)
                throw new BusinessException(409, "售后状态冲突");
            timeouts.onStageChanged(caseId);
            audit.record(buyerId, "AFTER_SALE_WITHDRAWN", caseId, "买家撤销售后", now);
            BusinessEventLog.committed("aftersale", "after_sale_withdrawn", "after_sale", caseId);
        });
        return view(caseId);
    }

    /** 买家登记退货运单；相同运单重复提交返回原结果。 */
    @Override
    public AfterSaleVO sendReturn(Long buyerId, Long caseId, ReturnShipmentDTO request) {
        String carrier = request.carrierName();
        String tracking = request.trackingNo();
        tx().executeWithoutResult(status -> {
            AfterSaleCase found = access.requireCase(caseId);
            access.buyerOrder(buyerId, found.getOrderId());
            promotions.lockSource(found.getOrderId());
            orderAccess.lock(found.getOrderId());
            AfterSaleCase sale = cases.selectForUpdate(caseId);
            if (sale.getType() != AfterSaleType.RETURN_REFUND)
                throw new BusinessException(409, "不是退货退款申请");
            ReturnShipment existing = returns.selectByCaseId(caseId);
            if (existing != null) {
                if (carrier.equals(existing.getCarrierName()) && tracking.equals(existing.getTrackingNo()))
                    return;
                throw new BusinessException(409, "退货运单已录入，信息不同");
            }
            if (sale.getStatus() != AfterSaleStatus.WAITING_RETURN)
                throw new BusinessException(409, "当前不能填写退货运单");
            LocalDateTime now = LocalDateTime.now(clock);
            ReturnShipment shipment = new ReturnShipment();
            shipment.setCaseId(caseId);
            shipment.setCarrierName(carrier);
            shipment.setTrackingNo(tracking);
            shipment.setSentAt(now);
            returns.insert(shipment);
            if (cases.transition(caseId, AfterSaleStatus.WAITING_RETURN, AfterSaleStatus.WAITING_RECEIPT) != 1)
                throw new BusinessException(409, "退货状态冲突");
            timeouts.onStageChanged(caseId);
            audit.record(buyerId, "RETURN_SHIPPED", caseId, "买家填写退货运单", now);
            BusinessEventLog.committed("aftersale", "return_shipped", "after_sale", caseId);
        });
        return view(caseId);
    }

    /** 店主确认退货签收；可重新销售时返还库存并记录流水。 */
    @Override
    public AfterSaleVO receiveReturn(Long merchantId, Long shopId, Long caseId, ReturnReceiptDTO request) {
        tx().executeWithoutResult(status -> {
            AfterSaleCase found = access.requireCase(caseId);
            access.merchantOrderForUpdate(merchantId, shopId, found.getOrderId());
            promotions.lockSource(found.getOrderId());
            Order order = orderAccess.lock(found.getOrderId());
            AfterSaleCase sale = cases.selectForUpdate(caseId);
            if (sale.getStatus() != AfterSaleStatus.WAITING_RECEIPT)
                throw new BusinessException(409, "当前不能确认收货");
            ReturnShipment shipment = returns.selectByCaseId(caseId);
            if (shipment == null || shipment.getReceivedAt() != null)
                throw new BusinessException(409, "退货运单状态异常");
            LocalDateTime now = LocalDateTime.now(clock);
            if (returns.markReceived(caseId, merchantId, now) != 1
                    || cases.transition(caseId, AfterSaleStatus.WAITING_RECEIPT, AfterSaleStatus.REFUNDING) != 1)
                throw new BusinessException(409, "退货签收状态冲突");
            timeouts.onStageChanged(caseId);
            if (request.restockable())
                completion.receivedRestockable(order, sale);
            audit.record(merchantId, "RETURN_RECEIVED", caseId, "商家确认收到退货", now);
            BusinessEventLog.committed("aftersale", "return_received", "after_sale", caseId);
        });
        return view(caseId);
    }

    @Override
    public AfterSaleVO refund(Long merchantId, Long shopId, Long caseId) {
        refundWorkflow.refund(merchantId, shopId, caseId);
        return view(caseId);
    }

    @Override
    public void refundFailedGroup(Long caseId) {
        refundWorkflow.refundFailedGroup(caseId);
    }

    @Override
    public AfterSaleVO syncRefund(Long merchantId, Long shopId, Long caseId) {
        refundWorkflow.syncRefund(merchantId, shopId, caseId);
        return view(caseId);
    }

    @Override
    public void reconcileUnknown() {
        refundWorkflow.reconcileUnknown();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelUnshippedZeroCash(Order order, List<OrderItem> orderItems) {
        if (orderAccess.shipment(order.getId()) != null || cases.hasOpen(order.getId()))
            throw new BusinessException(409, "已发货或有未结售后，不能取消订单");
        // 按实退件数兼容旧版随机取消键，也允许已部分退款的订单继续退剩余件数。
        var lines = refundLines.unshipped(order.getId(), orderItems, AfterSaleLines.RefundScope.REMAINING);
        if (lines.isEmpty())
            return;
        var now = LocalDateTime.now(clock);
        var sale = new AfterSaleCase();
        sale.setOrderId(order.getId());
        sale.setRequestKey(systemKey("ZERO_CANCEL:", order.getId()));
        sale.setType(AfterSaleType.REFUND_ONLY);
        sale.setStatus(AfterSaleStatus.REFUNDED);
        boolean pointsOrder = "POINTS".equals(order.getSettlementKind());
        sale.setCaseOrigin(pointsOrder ? "POINTS" : "ZERO_CASH");
        sale.setReason(pointsOrder ? "买家取消未发货积分兑换订单" : "买家取消未发货零现金订单");
        sale.setRefundAmount(BigDecimal.ZERO);
        sale.setRequestedAt(now);
        sale.setFinishedAt(now);
        cases.insert(sale);
        refundLines.save(sale.getId(), lines);
        completion.applyRefund(order, sale);
        audit.record(order.getUserId(), pointsOrder ? "POINTS_CANCELLED" : "ZERO_CASH_CANCELLED",
                sale.getId(), pointsOrder ? "未发货积分兑换订单已撤销履约" : "未发货零现金订单已撤销履约", now);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Long prepareFailedGroupRefund(Order order, List<OrderItem> orderItems) {
        Long previous = cases.failedGroupRefund(order.getId());
        if (previous != null)
            return previous;
        if (orderAccess.shipment(order.getId()) != null || cases.hasOpen(order.getId()))
            throw new BusinessException(409, "失败团已有发货或进行中售后");
        orderAccess.paidAttempt(order);
        orderAccess.stopFailedGroupFulfillment(order.getId());
        var now = LocalDateTime.now(clock);
        var lines = refundLines.unshipped(order.getId(), orderItems, AfterSaleLines.RefundScope.WHOLE_ORDER);
        var amount = lines.stream().map(AfterSaleItem::getRefundAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.compareTo(order.getTotalAmount()) != 0)
            throw new BusinessException(409, "失败团退款金额与支付金额不符");
        var sale = new AfterSaleCase();
        sale.setOrderId(order.getId());
        sale.setRequestKey(systemKey("GROUP_FAIL:", order.getId()));
        sale.setType(AfterSaleType.REFUND_ONLY);
        sale.setStatus(AfterSaleStatus.REFUNDING);
        sale.setCaseOrigin("GROUP_FAILED");
        sale.setReason("拼团失败自动全额退款");
        sale.setRefundAmount(amount);
        sale.setRequestedAt(now);
        cases.insert(sale);
        refundLines.save(sale.getId(), lines);
        timeouts.onStageChanged(sale.getId());
        audit.record(null, "AFTER_SALE_REQUESTED", sale.getId(), "拼团失败自动退款", now);
        return sale.getId();
    }

    /** 保留旧格式便于追踪。买家占用相同请求键时，系统单使用独立键。 */
    private String systemKey(String prefix, Long orderId) {
        String key = prefix + orderId;
        return cases.selectByRequestKey(orderId, key) == null ? key : prefix + UUID.randomUUID();
    }

    private AfterSaleVO view(Long caseId) {
        return views.detail(access.requireCase(caseId));
    }

    /** 为售后状态迁移建立短事务，外部退款调用在事务之外执行。 */
    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }
}
