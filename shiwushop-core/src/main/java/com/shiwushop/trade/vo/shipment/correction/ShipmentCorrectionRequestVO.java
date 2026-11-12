package com.shiwushop.trade.vo.shipment.correction;

/**
 * @param id 运单更正申请 ID
 * @param status 运单更正申请当前的状态
 */
public record ShipmentCorrectionRequestVO(
    /** 当前记录 ID。 */
    Long id,
    /** 物流更正状态：PENDING 待审、APPROVED 通过、REJECTED 驳回。 */
    String status
) {
}
