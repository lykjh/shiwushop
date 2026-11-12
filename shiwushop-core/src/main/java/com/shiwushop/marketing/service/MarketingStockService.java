package com.shiwushop.marketing.service;

import com.shiwushop.marketing.dto.StockTransfer;
import com.shiwushop.marketing.vo.StockPoolVO;
import com.shiwushop.marketing.vo.StockEntryPage;

import java.util.List;

/** 管理活动库存池和普通库存之间的划转。 */
public interface MarketingStockService {
    /** 按活动及管理权限查询可见的库存池余额。 */
    List<StockPoolVO> pools(Long actor, Long shop, Long activityId);

    /** 按活动 SKU 和游标查询库存划转流水。 */
    StockEntryPage entries(Long actor, Long shop, Long activitySkuId, Long afterId, int size);

    /** 在店铺和库存锁内执行划转，并按请求键记录流水。 */
    StockPoolVO.Transfer transfer(Long actor, Long shop, Long activitySkuId, String key, StockTransfer request);
}
