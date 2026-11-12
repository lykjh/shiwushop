package com.shiwushop.trade.vo.shipment.correction;

import java.util.List;

/**
 * @param currentVersion 记录当前的版本号
 * @param items 当前返回的明细列表
 */
public record ShipmentCorrectionHistoryPageVO(
    /** 当前物流信息的版本标识。 */
    int currentVersion,
    /** 当前对象的明细列表。 */
    List<ShipmentCorrectionHistoryVO> items
) {
}
