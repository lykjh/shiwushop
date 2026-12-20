package com.shiwushop.trade.service.impl;

import com.shiwushop.trade.vo.order.OrderItemVO;
import com.shiwushop.trade.vo.order.OrderSliceVO;
import com.shiwushop.trade.vo.order.OrderDetailVO;
import com.shiwushop.trade.vo.order.OrderSummaryVO;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shiwushop.common.BusinessException;
import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.common.pagination.PageSpec;
import com.shiwushop.common.privacy.PrivacyCipher;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.trade.mapper.order.OrderMapper;
import com.shiwushop.trade.mapper.order.OrderItemMapper;
import com.shiwushop.merchant.service.ShopService;
import com.shiwushop.trade.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderServiceImpl implements OrderService {
    /** 读写订单、付款和履约状态，并提供取消与到期任务查询。 */
    private final OrderMapper orderMapper;
    /** 读取订单明细、优惠分摊和会员权益核对所需的数据。 */
    private final OrderItemMapper orderItemMapper;
    /** 处理店铺的公开读取、管理及归属变更。 */
    private final ShopService shopService;
    /** 账号状态、角色检查和经营者资格。 */
    private final AccountAccess accountAccess;
    /** 商家归属检查。 */
    private final MerchantShopAccess merchantShopAccess;
    /** 加密和解密业务私密字段。 */
    private final PrivacyCipher privacyCipher;

    /** 仅向订单买家返回详情；通过归属检查后才解密下单时的收货快照。 */
    @Override
    public OrderDetailVO detail(Long userId, Long orderId) {
        accountAccess.checkActive(userId);
        Order order = orderMapper.selectOne(
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getId, orderId)
                        .eq(Order::getUserId, userId));

        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }
        Shop shop = order.getShopId() == null ? null : shopService.findById(order.getShopId());
        return toDetailVO(order, shop, false);
    }

    /** 按创建时间和 ID 游标列出买家订单，并拒绝其他买家的游标。 */
    @Override
    public OrderSliceVO list(Long userId, Long afterId, int size) {
        accountAccess.checkActive(userId);
        PageSpec.of(1, size);
        Order cursor = cursor(afterId);
        if (cursor != null && !userId.equals(cursor.getUserId()))
            throw new BusinessException(400, "订单游标无效");
        List<OrderSummaryVO> rows = orderMapper.selectBuyerSlice(userId,
                cursor == null ? null : cursor.getCreatedAt(), afterId, size + 1);
        return slice(rows, size);
    }

    /** 核对本店履约权限后按游标列出该店订单，阻止跨店游标混用。 */
    @Override
    public OrderSliceVO listMerchant(Long userId, Long shopId, Long afterId, int size) {

        PageSpec.of(1, size, "店铺或分页参数错误");
        merchantShopAccess.requireRole(userId, shopId, "FULFILLMENT", "店铺不存在");
        Order cursor = cursor(afterId);
        if (cursor != null && !shopId.equals(cursor.getShopId()))
            throw new BusinessException(400, "订单游标无效");
        List<OrderSummaryVO> rows = orderMapper.selectMerchantSlice(shopId,
                cursor == null ? null : cursor.getCreatedAt(), afterId, size + 1);
        return slice(rows, size);
    }

    /** 解析分页游标；非法或不存在的订单 ID 直接返回参数错误。 */
    private Order cursor(Long afterId) {
        if (afterId == null)
            return null;
        if (afterId <= 0)
            throw new BusinessException(400, "订单游标无效");
        Order order = orderMapper.selectById(afterId);
        if (order == null)
            throw new BusinessException(400, "订单游标无效");
        return order;
    }

    /** 利用多取的一行判断是否有下一页，并生成下一页游标。 */
    private OrderSliceVO slice(List<OrderSummaryVO> rows, int size) {
        boolean hasMore = rows.size() > size;
        List<OrderSummaryVO> items = hasMore ? rows.subList(0, size) : rows;
        if (!items.isEmpty()) {
            var summaries = orderMapper.rewardSummaries(items.stream().map(OrderSummaryVO::getId).toList());
            items.forEach(item -> item.setRewardSummary(summaries.get(item.getId())));
        }
        return new OrderSliceVO(items, hasMore, hasMore ? items.getLast().getId() : null);
    }

    /** 向店主或获授权的履约员工返回本店订单及发货所需的收货信息。 */
    @Override
    public OrderDetailVO detailMerchant(Long userId, Long shopId, Long orderId) {

        Shop shop = merchantShopAccess.requireRole(userId, shopId, "FULFILLMENT", "店铺不存在");
        Order order = orderMapper.selectOne(new LambdaQueryWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getShopId, shopId));
        if (order == null) {
            throw new BusinessException(404, "订单不存在");
        }
        return toDetailVO(order, shop, true);
    }

    /** 收货信息仅在通过买家或店铺归属校验后解密，订单中读取的是下单时快照。 */
    private OrderDetailVO toDetailVO(Order order, Shop shop, boolean merchant) {
        Long buyerId = order.getUserId();
        int version = order.getShippingKeyVersion();
        String consignee = privacyCipher.decrypt(buyerId, "orders:consignee", version, order.getConsigneeCiphertext());
        String phone = privacyCipher.decrypt(buyerId, "orders:phone", version, order.getPhoneCiphertext());
        String detail = privacyCipher.decrypt(buyerId, "orders:detail", version, order.getDetailCiphertext());
        return new OrderDetailVO(order.getId(), order.getShopId(),
                shop == null ? null : shop.getName(), order.getStatus().name(), order.getTotalAmount(),
                order.getStatus() == OrderStatus.UNPAID && order.getCancelRequestedAt() != null,
                new OrderDetailVO.AddressSnapshot(consignee, phone,
                        order.getProvince() + order.getCity() + order.getDistrict() + detail),
                itemsForOrder(order.getId(), merchant), order.getBusinessType(), order.getSettlementKind(),
                order.getFulfillmentState(),
                order.getMemberLevelCode(),
                order.getOriginalAmount() == null ? order.getTotalAmount() : order.getOriginalAmount(),
                order.getDiscountAmount(),
                0, orderMapper.rewardSummaries(List.of(order.getId())).get(order.getId()),
                order.getFullyReceivedAt(), orderMapper.fulfillmentProgress(order.getId()));
    }

    /** 读取订单明细并按成交单价与数量计算每项小计。 */
    private List<OrderItemVO> itemsForOrder(Long orderId, boolean merchant) {
        var benefits = orderItemMapper.benefits(orderId, merchant).stream()
                .collect(java.util.stream.Collectors.groupingBy(OrderItemVO.Benefit::orderItemId));
        return orderItemMapper.selectForOrder(orderId).stream()
                .map(item -> new OrderItemVO(item.getId(), item.getProductId(), item.getSkuId(),
                        item.getProductName(), item.getSkuSpec(), item.getQuantity(),
                        item.getUnitPrice(), item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())),
                        item.getItemKind(),
                        item.getOriginalUnitPrice() == null ? item.getUnitPrice() : item.getOriginalUnitPrice(),
                        item.getDiscountAmount(), item.getPayableAmount() == null ? item.getUnitPrice()
                        .multiply(BigDecimal.valueOf(item.getQuantity())) : item.getPayableAmount(),
                        item.getSourceActivityId(), benefits.getOrDefault(item.getId(), List.of())))
                .toList();
    }
}
