package com.shiwushop.product.service.impl;

import com.shiwushop.product.vo.stock.OrderDeduction;
import com.shiwushop.product.vo.stock.ReturnLine;
import com.shiwushop.product.vo.stock.ProductSale;
import com.shiwushop.common.BusinessException;
import com.shiwushop.merchant.service.MerchantShopAccess;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.entity.product.Sku;
import com.shiwushop.product.entity.inventory.MarketingInventoryMovement;
import com.shiwushop.product.vo.stock.MarketingStockMovement;
import com.shiwushop.product.dto.inventory.InventoryMovementReason;
import com.shiwushop.product.mapper.product.InventoryMovementMapper;
import com.shiwushop.product.mapper.product.InventoryMovementMapper.StockReturn;
import com.shiwushop.product.mapper.product.ProductMapper;
import com.shiwushop.product.mapper.product.SkuMapper;
import com.shiwushop.product.service.ProductStockService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.TreeMap;

/** 交易和售后只提交业务动作；库存与流水一起成功或随调用方事务回滚。 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class ProductStockServiceImpl implements ProductStockService {
    /** 读写商品 SKU，并提供受库存条件约束的数量更新。 */
    private final SkuMapper skus;
    /** 读写商品、品牌关系和销量，并查询公开商品列表。 */
    private final ProductMapper products;
    /** 保存和查询 SKU 的各类库存增减流水。 */
    private final InventoryMovementMapper movements;
    /** 商家归属检查。 */
    private final MerchantShopAccess shops;

    /** 活动划拨只改普通池；调用方在同一事务内改活动池并写对应流水。 */
    @Override
    public MarketingStockMovement moveNormalForMarketing(Long actorUserId, Long skuId, Long activitySkuId,
                                                          int normalDelta, String operationKey, String operationReason) {
        if (actorUserId == null || skuId == null || activitySkuId == null
                || actorUserId <= 0 || skuId <= 0 || activitySkuId <= 0
                || normalDelta == 0
                || operationKey == null || !operationKey.matches("[!-~]{1,64}"))
            throw new BusinessException(400, "活动划拨参数无效");
        String reason = normalDelta < 0 ? "MARKETING_ALLOCATE" : "MARKETING_RELEASE";
        if (!reason.equals(operationReason))
            throw new BusinessException(400, "活动划拨方向与原因不一致");

        Sku initialSku = skus.selectById(skuId);
        Product initialProduct = initialSku == null ? null : products.selectById(initialSku.getProductId());
        if (initialProduct == null)
            throw new BusinessException(404, "SKU不存在");
        shops.requireRoleForUpdate(actorUserId, initialProduct.getShopId(), "INVENTORY", "店铺不存在");
        Sku sku = skus.selectForUpdate(skuId);
        Product product = sku == null ? null : products.selectById(sku.getProductId());
        if (product == null || !initialProduct.getShopId().equals(product.getShopId())
                || skus.selectMarketingBinding(activitySkuId, skuId, product.getShopId()) == null)
            throw new BusinessException(404, "活动SKU与店铺不匹配");

        String scopedKey = "MARKETING:" + operationKey;
        MarketingInventoryMovement prior = movements.selectMarketingByKey(scopedKey);
        if (prior != null) {
            if (!skuId.equals(prior.getSkuId()) || !activitySkuId.equals(prior.getActivitySkuId())
                    || !actorUserId.equals(prior.getActorUserId()) || normalDelta != prior.getDelta()
                    || !reason.equals(prior.getReason()))
                throw new BusinessException(409, "活动划拨操作键与原请求冲突");
            return new MarketingStockMovement(prior.getId(), prior.getBalanceAfter(), prior.getDelta(), true);
        }
        if (normalDelta < 0 && !"ACTIVE".equals(sku.getStatus()))
            throw new BusinessException(409, "SKU已停售");
        long after = (long) sku.getStock() + normalDelta;
        if (after < 0 || after > Integer.MAX_VALUE)
            throw new BusinessException(409, "普通库存不足或超出上限");
        int changed = normalDelta < 0 ? skus.decreaseStock(skuId, -normalDelta)
                : skus.increaseStock(skuId, normalDelta);
        if (changed != 1)
            throw new BusinessException(409, "普通库存划拨失败");
        MarketingInventoryMovement movement = new MarketingInventoryMovement();
        movement.setSkuId(skuId);
        movement.setActivitySkuId(activitySkuId);
        movement.setActorUserId(actorUserId);
        movement.setReason(reason);
        movement.setDelta(normalDelta);
        movement.setBalanceAfter((int) after);
        movement.setOperationKey(scopedKey);
        try {
            if (movements.insertMarketing(movement) != 1)
                throw new IllegalStateException("普通库存划拨流水写入失败");
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "活动划拨操作键与原请求冲突", e);
        }
        return new MarketingStockMovement(movement.getId(), (int) after, normalDelta, false);
    }

    @Override
    public void deductForOrder(Long orderId, List<OrderDeduction> lines) {
        if (lines.isEmpty() || skus.deductForOrder(lines) != lines.size())
            throw new BusinessException(409, "库存不足", Map.of("reason", "OUT_OF_STOCK"), null);
        if (movements.insertOrderDeductions(orderId, lines) != lines.size())
            throw new BusinessException(409, "库存流水写入不完整");
    }

    @Override
    public void returnCancelledOrder(List<ReturnLine> lines) {
        restore(lines, InventoryMovementReason.ORDER_CANCEL_RETURN);
    }

    @Override
    public void returnRefund(List<ReturnLine> lines) {
        restore(lines, InventoryMovementReason.REFUND_RETURN);
    }

    private void restore(List<ReturnLine> lines, InventoryMovementReason reason) {
        if (lines.isEmpty())
            return;
        var ids = lines.stream().map(ReturnLine::skuId).distinct().sorted().toList();
        var locked = skus.selectForUpdateByIds(ids);
        var byId = new HashMap<Long, Sku>();
        for (var sku : locked)
            byId.put(sku.getId(), sku);
        if (byId.size() != ids.size())
            throw new BusinessException(409, "待返还的商品规格不存在");

        // 旧订单可有多行同一 SKU。库存只写最终值，流水保留原明细顺序与逐笔余额。
        var rows = new ArrayList<StockReturn>(lines.size());
        for (var line : lines) {
            var sku = byId.get(line.skuId());
            long balance = (long) sku.getStock() + line.quantity();
            if (line.quantity() <= 0 || balance > Integer.MAX_VALUE)
                throw new BusinessException(409, "库存返还数量异常或超出上限");
            sku.setStock((int) balance);
            rows.add(new StockReturn(line, (int) balance));
        }
        if (skus.restoreStock(locked) != locked.size())
            throw new BusinessException(409, "库存返还失败");
        if (movements.insertReturns(reason, rows) != rows.size())
            throw new BusinessException(409, "库存返还流水写入不完整");
    }

    @Override
    public void recordSales(List<ProductSale> sales) {
        if (sales.isEmpty())
            return;
        var quantities = new TreeMap<Long, Long>();
        for (var sale : sales)
            quantities.merge(sale.productId(), sale.quantity(), Math::addExact);
        products.increaseSoldCounts(quantities.entrySet().stream()
                .map(entry -> new ProductSale(entry.getKey(), entry.getValue())).toList());
    }
}
