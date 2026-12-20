package com.shiwushop.aftersale.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.aftersale.entity.AfterSaleItem;
import com.shiwushop.aftersale.entity.ReturnDestinationRecord;
import com.shiwushop.aftersale.entity.refund.RefundAttempt;
import com.shiwushop.aftersale.entity.shipment.ReturnShipment;
import com.shiwushop.aftersale.mapper.AfterSaleItemMapper;
import com.shiwushop.aftersale.mapper.ReturnDestinationMapper;
import com.shiwushop.aftersale.mapper.refund.RefundAttemptMapper;
import com.shiwushop.aftersale.mapper.shipment.ReturnShipmentMapper;
import com.shiwushop.aftersale.vo.AfterSaleSliceVO;
import com.shiwushop.aftersale.vo.AfterSaleVO;
import com.shiwushop.merchant.service.ShopReturnProfileService;
import com.shiwushop.merchant.vo.shop.ReturnDestinationSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

/** 只组装已通过订单或店铺归属校验的售后单，列表与详情共用返回口径。 */
@Component
@RequiredArgsConstructor
class AfterSaleViews {
    private final AfterSaleItemMapper items;
    private final ReturnShipmentMapper returns;
    private final RefundAttemptMapper refunds;
    private final ReturnDestinationMapper destinations;
    private final ShopReturnProfileService returnProfiles;

    AfterSaleSliceVO page(List<AfterSaleCase> rows, int limit) {
        if (rows.isEmpty())
            return new AfterSaleSliceVO(List.of(), null);
        boolean hasMore = rows.size() > limit;
        var page = hasMore ? rows.subList(0, limit) : rows;
        var ids = page.stream().map(AfterSaleCase::getId).toList();
        var lines = items.selectForPage(ids).stream().collect(groupingBy(AfterSaleItem::getCaseId));
        var shipments = returns.selectList(Wrappers.<ReturnShipment>lambdaQuery().in(ReturnShipment::getCaseId, ids))
                .stream().collect(toMap(ReturnShipment::getCaseId, identity()));
        var attempts = refunds.selectLatestForPage(ids).stream().collect(toMap(RefundAttempt::getCaseId, identity()));
        var addresses = destinations.selectByIds(ids).stream().collect(toMap(ReturnDestinationRecord::getCaseId, identity()));
        var views = page.stream().map(sale -> {
            Long id = sale.getId();
            return assemble(sale, lines.getOrDefault(id, List.of()), shipments.get(id), attempts.get(id), addresses.get(id));
        }).toList();
        return new AfterSaleSliceVO(views, hasMore ? ids.getLast() : null);
    }

    AfterSaleVO detail(AfterSaleCase sale) {
        Long id = sale.getId();
        return assemble(sale, items.selectForCase(id), returns.selectByCaseId(id), refunds.selectLatest(id),
                destinations.selectById(id));
    }

    private AfterSaleVO assemble(AfterSaleCase sale, List<AfterSaleItem> details, ReturnShipment returned,
                                 RefundAttempt attempt, ReturnDestinationRecord destination) {
        var lines = details.stream()
                .map(item -> new AfterSaleVO.Item(item.getOrderItemId(), item.getQuantity(), item.getRefundAmount()))
                .toList();
        return new AfterSaleVO(sale.getId(), sale.getOrderId(), sale.getType().name(), sale.getStatus().name(),
                sale.getReason(), sale.getRefundAmount(), sale.getRequestedAt(), sale.getFinishedAt(),
                sale.getReviewReason(), lines,
                returned == null ? null : new AfterSaleVO.ReturnInfo(returned.getCarrierName(),
                        returned.getTrackingNo(), returned.getSentAt(), returned.getReceivedAt()),
                attempt == null ? null : new AfterSaleVO.RefundInfo(attempt.getStatus().name(),
                        attempt.getOutRequestNo(), attempt.getRequestedAt(), attempt.getResolvedAt()),
                destination == null ? null : returnProfiles.decryptReturnDestination(new ReturnDestinationSnapshot(
                        destination.getShopId(), destination.getKeyVersion(), destination.getConsigneeCiphertext(),
                        destination.getPhoneCiphertext(), destination.getProvince(), destination.getCity(),
                        destination.getDistrict(), destination.getDetailCiphertext())));
    }
}
