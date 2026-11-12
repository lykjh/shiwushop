package com.shiwushop.product.service;

import com.shiwushop.product.dto.inventory.InventoryMovementQuery;
import com.shiwushop.product.vo.inventory.InventoryMovementPageVO;

/** 按商家归属查询 SKU 的库存流水。 */
public interface InventoryMovementService {
    /** 只读本店 SKU 流水；按 ID 游标分页，新写入不改变后续页边界。 */
    InventoryMovementPageVO list(Long userId, Long shopId, Long skuId, InventoryMovementQuery query);
}
