package com.shiwushop.aftersale.service.impl;

import com.shiwushop.aftersale.dto.AfterSaleCreateDTO;
import com.shiwushop.aftersale.entity.AfterSaleItem;
import com.shiwushop.aftersale.entity.status.AfterSaleType;
import com.shiwushop.aftersale.mapper.AfterSaleItemMapper;
import com.shiwushop.common.BusinessException;
import com.shiwushop.marketing.RefundUnits;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.trade.entity.shipment.ShipmentAllocation;
import com.shiwushop.trade.entity.status.ShipmentStatus;
import com.shiwushop.trade.service.AfterSaleOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 在订单锁下按订单项归集占用和实际分包，现金分摊与可退件数使用同一份记录。 */
@Component
@RequiredArgsConstructor
public class AfterSaleLines {
    private static final int APPLY_DAYS_AFTER_CONFIRM = 7;

    private final AfterSaleOrderService orders;
    private final AfterSaleItemMapper items;
    private final ObjectMapper json;

    boolean matches(Long caseId, List<AfterSaleCreateDTO.Item> requested) {
        var existing = items.selectForCase(caseId);
        if (existing.size() != requested.size())
            return false;
        var byItem = new HashMap<Long, AfterSaleItem>();
        for (var line : existing)
            byItem.put(line.getOrderItemId(), line);
        for (var item : requested) {
            var line = item == null ? null : byItem.remove(item.orderItemId());
            if (line == null || !line.getQuantity().equals(item.quantity())
                    || item.shipmentId() != null && !item.shipmentId().equals(line.getSourceShipmentId())
                    || item.sourceKind() != null && !item.sourceKind().equals(line.getSourceKind()))
                return false;
        }
        return true;
    }

    List<AfterSaleItem> requested(Order order, List<AfterSaleCreateDTO.Item> requests,
                                  AfterSaleType type, LocalDateTime now) {
        long orderId = order.getId();
        var originals = orders.itemsForOrder(orderId).stream()
                .collect(Collectors.toMap(OrderItem::getId, Function.identity()));
        var allocations = orders.allocations(orderId).stream()
                .collect(Collectors.groupingBy(ShipmentAllocation::orderItemId));
        var reserved = reservations(orderId);
        var seen = new HashSet<Long>();
        var result = new ArrayList<AfterSaleItem>(requests.size());
        for (var request : requests) {
            long id = request.orderItemId();
            if (!seen.add(id))
                throw new BusinessException(400, "售后商品明细无效或重复");
            var original = originals.get(id);
            if (original == null)
                throw new BusinessException(404, "订单商品不存在");
            var occupied = reserved.getOrDefault(id, List.of());
            if (request.quantity() > remaining(original, occupied))
                throw new BusinessException(409, "申请件数超过可退件数");

            var source = sourceFor(original, allocations.getOrDefault(id, List.of()), occupied, request, type, now);
            var line = line(original, request.quantity(), source);
            if (Integer.valueOf(1).equals(order.getPricingVersion()))
                freezeRefund(original, line, occupied);
            else
                line.setRefundAmount(original.getUnitPrice().multiply(BigDecimal.valueOf(request.quantity())));
            result.add(line);
        }
        return result;
    }

    /** 取消时只退剩余件数，失败团必须能全额退款。 */
    enum RefundScope { REMAINING, WHOLE_ORDER }

    List<AfterSaleItem> unshipped(Long orderId, List<OrderItem> originals, RefundScope scope) {
        var reserved = reservations(orderId);
        var result = new ArrayList<AfterSaleItem>();
        for (var item : originals) {
            var occupied = reserved.getOrDefault(item.getId(), List.of());
            int quantity = remaining(item, occupied);
            if (quantity < 0)
                throw new BusinessException(409, "已占用件数超过订单商品件数");
            if (scope == RefundScope.WHOLE_ORDER && quantity != item.getQuantity())
                throw new BusinessException(409, "失败团已有售后占用，不能重复退款");
            if (quantity == 0)
                continue;
            var line = line(item, quantity, null);
            freezeRefund(item, line, occupied);
            result.add(line);
        }
        return result;
    }

    void save(Long caseId, List<AfterSaleItem> lines) {
        if (!lines.isEmpty() && items.insertLines(caseId, lines) != lines.size())
            throw new BusinessException(409, "售后明细保存失败");
    }

    private Map<Long, List<AfterSaleItem>> reservations(long orderId) {
        return items.reservations(orderId).stream().collect(Collectors.groupingBy(AfterSaleItem::getOrderItemId));
    }

    private int remaining(OrderItem item, List<AfterSaleItem> occupied) {
        return item.getQuantity() - occupied.stream().mapToInt(AfterSaleItem::getQuantity).sum();
    }

    private AfterSaleItem line(OrderItem original, int quantity, Long shipmentId) {
        var line = new AfterSaleItem();
        line.setOrderItemId(original.getId());
        line.setQuantity(quantity);
        line.setSourceKind(shipmentId == null ? "UNSHIPPED" : "SHIPMENT");
        line.setSourceShipmentId(shipmentId);
        return line;
    }

    private void freezeRefund(OrderItem original, AfterSaleItem line, List<AfterSaleItem> reserved) {
        var units = new RefundUnits(original.getPayableAmount(), original.getQuantity());
        try {
            for (var item : reserved) {
                var snapshot = item.getUnitAllocation();
                units.reserve(item.getQuantity(), snapshot == null ? null : json.readValue(snapshot, RefundUnits.Range[].class));
            }
        } catch (JacksonException | IllegalStateException invalid) {
            throw new BusinessException(409, "历史退款分摊明细异常，请核对后重试", invalid);
        }
        var ranges = units.select(line.getQuantity());
        line.setUnitAllocation(json.writeValueAsString(ranges));
        line.setRefundAmount(BigDecimal.valueOf(ranges.stream().mapToLong(RefundUnits.Range::cashMinor).sum(), 2));
    }

    private record Available(ShipmentAllocation shipment, int quantity) {}

    /** 一个申请明细只能绑定一个来源。混合来源要求指定包裹或单独申请未发货件数。 */
    private Long sourceFor(OrderItem original, List<ShipmentAllocation> allocations, List<AfterSaleItem> occupied,
                           AfterSaleCreateDTO.Item request, AfterSaleType type, LocalDateTime now) {
        int unshipped = original.getQuantity();
        Map<Long, Integer> used = new HashMap<>();
        for (var line : occupied) {
            if ("UNSHIPPED".equals(line.getSourceKind()))
                unshipped -= line.getQuantity();
            else if ("SHIPMENT".equals(line.getSourceKind()))
                used.merge(line.getSourceShipmentId(), line.getQuantity(), Integer::sum);
        }
        Map<Long, Available> candidates = new HashMap<>();
        for (var allocation : allocations) {
            if (!"COMPLETE".equals(allocation.allocationState()))
                throw new BusinessException(409, "包裹件数待核实");
            unshipped -= allocation.quantity();
            int balance = allocation.quantity() - used.getOrDefault(allocation.shipmentId(), 0);
            if (balance > 0)
                candidates.put(allocation.shipmentId(), new Available(allocation, balance));
        }

        var selected = choose(request, type, unshipped, candidates);
        if (selected == null) {
            if (request.quantity() > unshipped)
                throw new BusinessException(409, "申请件数超过未发货余额");
            return null;
        }
        if (request.quantity() > selected.quantity())
            throw new BusinessException(409, "申请件数超过包裹可退件数");
        var shipment = selected.shipment();
        if (shipment.status() == ShipmentStatus.CONFIRMED
                && now.isAfter(shipment.confirmedAt().plusDays(APPLY_DAYS_AFTER_CONFIRM)))
            throw new BusinessException(409, "售后申请期限已过");
        return shipment.shipmentId();
    }

    private Available choose(AfterSaleCreateDTO.Item request, AfterSaleType type,
                             int unshipped, Map<Long, Available> candidates) {
        if (request.shipmentId() != null) {
            if ("UNSHIPPED".equals(request.sourceKind()))
                throw new BusinessException(400, "退款来源与包裹不一致");
            var selected = candidates.get(request.shipmentId());
            if (selected == null)
                throw new BusinessException(409, "指定包裹没有可退件数");
            return selected;
        }
        if ("UNSHIPPED".equals(request.sourceKind())) {
            if (type != AfterSaleType.REFUND_ONLY || unshipped <= 0)
                throw new BusinessException(409, "没有可退的未发货件数");
            return null;
        }
        if (candidates.size() == 1 && (type == AfterSaleType.RETURN_REFUND || unshipped == 0))
            return candidates.values().iterator().next();
        if (candidates.isEmpty() && unshipped > 0 && type == AfterSaleType.REFUND_ONLY
                && !"SHIPMENT".equals(request.sourceKind()))
            return null;
        throw new BusinessException(409, "请指定退款包裹或单独申请未发货件数");
    }
}
