package com.shiwushop.trade.service.impl;

import com.shiwushop.trade.dto.shipment.ShipmentCreateDTO;
import com.shiwushop.trade.dto.shipment.ShipmentPackageCreateDTO;
import com.shiwushop.trade.vo.shipment.ShipmentVO;
import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.shipment.Shipment;
import com.shiwushop.trade.entity.shipment.ShipmentAllocation;
import com.shiwushop.trade.entity.status.ConfirmSource;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.entity.status.ShipmentStatus;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.shipment.ShipmentSignedEvent;
import org.springframework.context.ApplicationEventPublisher;
import com.shiwushop.trade.mapper.shipment.ShipmentAuditMapper;
import com.shiwushop.trade.mapper.shipment.ShipmentMapper;
import com.shiwushop.trade.mapper.shipment.ShipmentItemMapper;
import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.member.service.MemberRewardService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ShipmentServiceImpl implements ShipmentService {
    /** 包裹签收后自动确认收货的期限，单位为天。 */
    private static final int AUTO_CONFIRM_DAYS = 3;

    @Value("${shop.shipment.simulation-enabled:false}")
    private boolean simulationEnabled;

    /** 读写订单包裹、收货状态和自动确认收货待处理数据。 */
    private final ShipmentMapper shipmentMapper;
    /** 保存包裹明细，并按退款结果核算应发和已收件数。 */
    private final ShipmentItemMapper shipmentItems;
    /** 读写订单、付款和履约状态，并提供取消与到期任务查询。 */
    private final OrderMapper orderMapper;
    /** 签收事务提交后投递自动收货消息。 */
    private final ApplicationEventPublisher events;
    /** 保存发货、收货及运单相关操作的审计事件。 */
    private final ShipmentAuditMapper auditMapper;
    /** 商家归属检查。 */
    private final MerchantShopAccess merchantShopAccess;
    /** 账号状态、角色检查和经营者资格。 */
    private final AccountAccess accountAccess;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;
    /** 所有权益写入加入调用方事务。 */
    private final MemberRewardService memberRewards;

    /** 旧入口只发一个包裹；重复相同运单返回原记录，多包裹改走指定件数入口。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentVO ship(Long userId, Long shopId, Long orderId, ShipmentCreateDTO request) {
        lockForShipment(userId, shopId, orderId);
        var existing = shipmentMapper.selectAllByOrderId(orderId);
        if (!existing.isEmpty())
            return replaySingle(existing, request);

        var lines = shipmentItems.availableForOrder(orderId).stream()
                .filter(item -> item.quantity() > 0)
                .map(item -> new ShipmentPackageCreateDTO.Item(item.orderItemId(), item.quantity()))
                .toList();
        if (lines.isEmpty())
            throw new BusinessException(409, "订单没有可发货件数");
        return createPackage(userId, orderId, "LEGACY", request.carrierName(), request.trackingNo(), lines);
    }

    private ShipmentVO replaySingle(List<Shipment> rows, ShipmentCreateDTO request) {
        var first = rows.getFirst();
        if (rows.size() != 1 || !request.carrierName().equals(first.getCarrierName())
                || !request.trackingNo().equals(first.getTrackingNo()))
            throw new BusinessException(409, "订单已有包裹，请使用逐包发货入口");
        return toVO(first);
    }

    /** 订单锁串行化发货件数和幂等键，同一请求不再占用第二次件数。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentVO shipPackage(Long userId, Long shopId, Long orderId, ShipmentPackageCreateDTO request) {
        lockForShipment(userId, shopId, orderId);
        Shipment existing = shipmentMapper.selectByRequestKeyForUpdate(orderId, request.requestKey());
        if (existing != null)
            return replayPackage(existing, request);

        checkQuantities(orderId, request.items());
        return createPackage(userId, orderId, request.requestKey(), request.carrierName(),
                request.trackingNo(), request.items());
    }

    private ShipmentVO replayPackage(Shipment existing, ShipmentPackageCreateDTO request) {
        var saved = toVO(existing);
        if (!existing.getCarrierName().equals(request.carrierName())
                || !existing.getTrackingNo().equals(request.trackingNo())
                || !saved.items().equals(sortedItems(request.items())))
            throw new BusinessException(409, "发货幂等键对应的内容不同");
        return saved;
    }

    private List<ShipmentVO.Item> sortedItems(List<ShipmentPackageCreateDTO.Item> lines) {
        return lines.stream().map(line -> new ShipmentVO.Item(line.orderItemId(), line.quantity()))
                .sorted(Comparator.comparing(ShipmentVO.Item::orderItemId)).toList();
    }

    private void checkQuantities(Long orderId, List<ShipmentPackageCreateDTO.Item> lines) {
        var balances = new HashMap<Long, Integer>();
        for (var row : shipmentItems.availableForOrder(orderId))
            balances.put(row.orderItemId(), row.quantity());
        var seen = new HashSet<Long>();
        for (var line : lines) {
            if (line.orderItemId() == null || line.quantity() <= 0 || !seen.add(line.orderItemId()))
                throw new BusinessException(400, "发货明细无效或重复");
            Integer available = balances.get(line.orderItemId());
            if (available == null)
                throw new BusinessException(404, "订单商品不存在");
            if (line.quantity() > available)
                throw new BusinessException(409, "发货件数超过可发件数");
        }
    }

    /** 权限检查可能先读过账号。拿到订单锁后，按已提交的数据检查售后和剩余件数。 */
    private void lockForShipment(Long userId, Long shopId, Long orderId) {
        merchantShopAccess.requireRoleForUpdate(userId, shopId, "FULFILLMENT", "店铺不存在");
        Order order = orderMapper.selectForUpdate(orderId);
        if (order == null || !shopId.equals(order.getShopId()))
            throw new BusinessException(404, "订单不存在");
        if ("STOPPED".equals(order.getFulfillmentState()))
            throw new BusinessException(409, "订单履约已停止，不能发货");
        if (!"READY".equals(order.getFulfillmentState()))
            throw new BusinessException(409, "订单尚未具备发货资格");
        if (order.getStatus() != OrderStatus.PAID)
            throw new BusinessException(409, "订单尚未付款");
        if (shipmentMapper.unresolvedAllocationCount(order.getId()) > 0
                || shipmentMapper.unresolvedAfterSaleCount(order.getId()) > 0)
            throw new BusinessException(409, "包裹件数待核实或售后未结，不能发货");
    }

    private ShipmentVO createPackage(Long userId, Long orderId, String key, String carrier, String trackingNo,
                                     List<ShipmentPackageCreateDTO.Item> lines) {
        LocalDateTime now = LocalDateTime.now(businessClock).truncatedTo(ChronoUnit.SECONDS);
        Shipment shipment = new Shipment();
        shipment.setOrderId(orderId);
        shipment.setRequestKey(key);
        shipment.setAllocationState("COMPLETE");
        shipment.setCarrierName(carrier);
        shipment.setTrackingNo(trackingNo);
        shipment.setStatus(ShipmentStatus.SHIPPED);
        shipment.setShippedByUserId(userId);
        shipment.setShippedAt(now);
        if (shipmentMapper.insert(shipment) != 1 || shipmentItems.insertLines(shipment.getId(), lines) != lines.size())
            throw new BusinessException(409, "发货明细保存失败");
        auditMapper.record(userId, "SHIPMENT_CREATED", shipment.getId(), "商家发货", now);
        BusinessEventLog.committed("trade", "shipment_created", "shipment", shipment.getId());
        return toVO(shipment, sortedItems(lines));
    }

    /** 核对店铺归属后查看运单；尚未发货时返回未发货状态。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ShipmentVO merchantDetail(Long userId, Long shopId, Long orderId) {
        requireMerchantOrder(userId, shopId, orderId);
        return single(orderId);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ShipmentVO> merchantPackages(Long userId, Long shopId, Long orderId) {
        requireMerchantOrder(userId, shopId, orderId);
        return packages(orderId);
    }

    private void requireMerchantOrder(Long userId, Long shopId, Long orderId) {
        merchantShopAccess.requireRole(userId, shopId, "FULFILLMENT", "店铺不存在");
        Order order = orderMapper.selectById(orderId);
        if (order == null || !shopId.equals(order.getShopId()))
            throw new BusinessException(404, "订单不存在");
    }

    /** 核对买家与订单归属后查看运单，避免泄露其他用户的物流信息。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ShipmentVO buyerDetail(Long userId, Long orderId) {
        requireBuyerOrder(userId, orderId);
        return single(orderId);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<ShipmentVO> buyerPackages(Long userId, Long orderId) {
        requireBuyerOrder(userId, orderId);
        return packages(orderId);
    }

    private void requireBuyerOrder(Long userId, Long orderId) {
        accountAccess.checkActive(userId);
        Order order = orderMapper.selectById(orderId);
        if (order == null || !userId.equals(order.getUserId()))
            throw new BusinessException(404, "订单不存在");
    }

    private ShipmentVO single(Long orderId) {
        List<Shipment> rows = shipmentMapper.selectAllByOrderId(orderId);
        if (rows.size() > 1)
            throw new BusinessException(409, "订单有多个包裹，请使用包裹列表");
        if (rows.isEmpty())
            return new ShipmentVO(null, orderId, "NOT_SHIPPED", null, null,
                    null, null, null, null, null, null, List.of(), simulationEnabled);
        return toVO(rows.getFirst());
    }

    private List<ShipmentVO> packages(Long orderId) {
        var rows = shipmentMapper.selectAllByOrderId(orderId);
        if (rows.isEmpty())
            return List.of();
        var lines = shipmentItems.allocations(orderId).stream()
                .collect(Collectors.groupingBy(ShipmentAllocation::shipmentId,
                        Collectors.mapping(item -> new ShipmentVO.Item(item.orderItemId(), item.quantity()),
                                Collectors.toUnmodifiableList())));
        return rows.stream().map(row -> toVO(row, lines.getOrDefault(row.getId(), List.of()))).toList();
    }

    /** 锁定订单和运单后确认收货；重复确认保持原结果并只记录一次审计。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentVO confirmByBuyer(Long userId, Long orderId) {
        Order order = lockBuyerOrder(userId, orderId);
        List<Shipment> rows = shipmentMapper.selectAllByOrderId(orderId);
        if (rows.isEmpty())
            throw new BusinessException(409, "订单尚未发货");
        if (rows.size() > 1)
            throw new BusinessException(409, "订单有多个包裹，请指定包裹确认");
        Shipment shipment = shipmentMapper.selectByIdForUpdate(rows.getFirst().getId());
        return confirmLocked(order, shipment, userId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentVO confirmPackageByBuyer(Long userId, Long orderId, Long shipmentId) {
        Order order = lockBuyerOrder(userId, orderId);
        Shipment shipment = shipmentMapper.selectByIdForUpdate(shipmentId);
        if (shipment == null || !orderId.equals(shipment.getOrderId()))
            throw new BusinessException(404, "包裹不存在");
        return confirmLocked(order, shipment, userId);
    }

    private Order lockBuyerOrder(Long userId, Long orderId) {
        accountAccess.checkActive(userId);
        Order order = orderMapper.selectForUpdate(orderId);
        if (order == null || !userId.equals(order.getUserId()))
            throw new BusinessException(404, "订单不存在");
        return order;
    }

    private ShipmentVO confirmLocked(Order order, Shipment shipment, Long userId) {
        if (shipment.getStatus() != ShipmentStatus.SHIPPED)
            return toVO(shipment);
        if (!"COMPLETE".equals(shipment.getAllocationState())
                || shipmentItems.packageEffectiveQuantity(shipment.getId()) <= 0)
            throw new BusinessException(409, "包裹件数待核实或已全部退款");
        LocalDateTime now = LocalDateTime.now(businessClock);
        if (shipmentMapper.confirm(shipment.getId(), ConfirmSource.BUYER, now) != 1) {
            return toVO(shipmentMapper.selectByIdForUpdate(shipment.getId()));
        }
        auditMapper.record(userId, "SHIPMENT_CONFIRMED_BY_BUYER", shipment.getId(), "买家确认收货", now);
        shipment.setStatus(ShipmentStatus.CONFIRMED);
        shipment.setConfirmedAt(now);
        shipment.setConfirmSource(ConfirmSource.BUYER);
        maybeCompleteReceipt(order);
        BusinessEventLog.committed("trade", "shipment_confirmed_by_buyer", "shipment", shipment.getId());
        return toVO(shipment);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShipmentVO simulateTracking(Long userId, Long shopId, Long orderId, Long shipmentId,
                                       SimulatedTrackingStep step) {
        if (!simulationEnabled)
            throw new BusinessException(404, "模拟物流未开启");
        merchantShopAccess.requireOwnedForUpdate(userId, shopId, "店铺不存在");
        Order order = orderMapper.selectForUpdate(orderId);
        if (order == null || !shopId.equals(order.getShopId()))
            throw new BusinessException(404, "订单不存在");
        Shipment shipment = shipmentMapper.selectByIdForUpdate(shipmentId);
        if (shipment == null || !orderId.equals(shipment.getOrderId()))
            throw new BusinessException(404, "包裹不存在");
        if (order.getStatus() != OrderStatus.PAID || !"READY".equals(order.getFulfillmentState())
                || !"COMPLETE".equals(shipment.getAllocationState())
                || shipmentItems.packageEffectiveQuantity(shipmentId) <= 0)
            throw new BusinessException(409, "包裹当前不能推进物流");
        if (shipment.getCarrierSignedAt() != null)
            return toVO(shipment);

        LocalDateTime now = LocalDateTime.now(businessClock).truncatedTo(ChronoUnit.SECONDS);
        if (now.isBefore(shipment.getShippedAt()))
            throw new BusinessException(409, "当前时间早于包裹发货时间");
        if (step == SimulatedTrackingStep.IN_TRANSIT) {
            if (shipment.getSimulatedInTransitAt() != null) return toVO(shipment);
            if (shipmentMapper.recordSimulatedTransit(shipmentId, now) != 1)
                throw new IllegalStateException("包裹运输节点未保存");
            shipment.setSimulatedInTransitAt(now);
        } else if (step == SimulatedTrackingStep.SIGNED) {
            recordSigning(shipment, now);
        } else {
            throw new BusinessException(400, "物流节点不正确");
        }
        return toVO(shipment);
    }

    private void recordSigning(Shipment shipment, LocalDateTime signedAt) {
        if (shipment.getSimulatedInTransitAt() != null && signedAt.isBefore(shipment.getSimulatedInTransitAt()))
            throw new BusinessException(409, "当前时间早于包裹运输时间");
        LocalDateTime deadline = signedAt.plusDays(AUTO_CONFIRM_DAYS);
        if (shipmentMapper.recordCarrierSigning(shipment.getId(), signedAt, deadline) != 1)
            throw new IllegalStateException("包裹签收时间未保存");
        shipment.setCarrierSignedAt(signedAt);
        shipment.setAutoConfirmAt(deadline);
        if (shipment.getStatus() == ShipmentStatus.SHIPPED)
            events.publishEvent(new ShipmentSignedEvent(shipment.getId(), deadline));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean confirmDue(Long shipmentId) {
        // 与买家手动确认使用相同的订单锁和状态条件，避免重复确认。
        Shipment found = shipmentMapper.selectById(shipmentId);
        if (found == null)
            return true;
        Order order = orderMapper.selectForUpdate(found.getOrderId());
        if (order == null)
            return true;
        Shipment shipment = shipmentMapper.selectByIdForUpdate(shipmentId);
        LocalDateTime now = LocalDateTime.now(businessClock);
        if (shipment == null || !order.getId().equals(shipment.getOrderId())
                || shipment.getStatus() != ShipmentStatus.SHIPPED
                || shipment.getCarrierSignedAt() == null || shipment.getAutoConfirmAt() == null)
            return true;
        if ("STOPPED".equals(order.getFulfillmentState())
                || !"COMPLETE".equals(shipment.getAllocationState())
                || shipmentItems.packageEffectiveQuantity(shipmentId) <= 0)
            return true;
        if (shipment.getAutoConfirmAt().isAfter(now))
            return false;
        if (shipmentMapper.confirm(shipment.getId(), ConfirmSource.SYSTEM, now) == 1) {
            maybeCompleteReceipt(order);
            auditMapper.record(null, "SHIPMENT_CONFIRMED_BY_SYSTEM", shipment.getId(), "到期自动确认收货", now);
            BusinessEventLog.committed("trade", "shipment_confirmed_by_system", "shipment", shipment.getId());
        }
        return true;
    }

    /** 仅全部有效件数收齐时记录一次订单事实；非现金明细不生成消费成长资格。 */
    private void maybeCompleteReceipt(Order order) {
        if (order.getFullyReceivedAt() != null || shipmentMapper.unresolvedAllocationCount(order.getId()) > 0)
            return;
        int required = shipmentItems.requiredQuantity(order.getId());
        if (required <= 0 || shipmentItems.confirmedEffectiveQuantity(order.getId()) != required)
            return;
        LocalDateTime at = shipmentItems.lastEffectiveConfirmation(order.getId());
        if (at != null && orderMapper.markFullyReceived(order.getId(), at) == 1) {
            order.setFullyReceivedAt(at);
            if ("CASH".equals(order.getSettlementKind()))
                memberRewards.receiptConfirmed(order.getId(), at);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reconcileReceiptAfterRefund(Long orderId) {
        Order order = orderMapper.selectForUpdate(orderId);
        if (order != null)
            maybeCompleteReceipt(order);
    }

    /** 每轮最多取 50 个达到自动确认时间的运单 ID，交给后台逐个处理。 */
    @Override
    public List<Long> dueShipmentIds() {
        return shipmentMapper.selectDueIds(LocalDateTime.now(businessClock), 50);
    }

    /** 将运单状态、追踪信息和确认来源转换为对外响应。 */
    private ShipmentVO toVO(Shipment shipment) {
        List<ShipmentVO.Item> lines = shipmentItems.selectForShipment(shipment.getId()).stream()
                .map(item -> new ShipmentVO.Item(item.getOrderItemId(), item.getQuantity())).toList();
        return toVO(shipment, lines);
    }

    private ShipmentVO toVO(Shipment shipment, List<ShipmentVO.Item> lines) {
        return new ShipmentVO(shipment.getId(), shipment.getOrderId(), shipment.getStatus().name(),
                shipment.getCarrierName(), shipment.getTrackingNo(), shipment.getShippedAt(),
                shipment.getSimulatedInTransitAt(), shipment.getCarrierSignedAt(),
                shipment.getCarrierSignedAt() == null ? null : shipment.getAutoConfirmAt(), shipment.getConfirmedAt(),
                shipment.getConfirmSource() == null ? null : shipment.getConfirmSource().name(), lines, simulationEnabled);
    }
}
