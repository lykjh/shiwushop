package com.shiwushop.trade.vo.shipment.correction;

import java.time.LocalDateTime;

/**
 * @param id 运单更正申请 ID
 * @param originalVersion 业务变更开始前的记录版本
 * @param oldCarrierName 更正前保存的承运商名称
 * @param oldTrackingNo 更正前保存的物流单号
 * @param newCarrierName 申请更正后的承运商名称
 * @param newTrackingNo 申请更正后的物流单号
 * @param reason 运单更正申请此次处理或状态变化的原因
 * @param requestedBy 提交本次申请的用户 ID
 * @param requestedAt 申请发起的时间
 * @param decidedBy 作出审核决定的用户 ID
 * @param decidedAt 审核决定的记录时间
 */
public record ShipmentCorrectionHistoryVO(
    /** 当前记录 ID。 */
    Long id,
    /** 提交物流更正时读取的原版本标识。 */
    int originalVersion,
    /** 更正前的物流承运商名称。 */
    String oldCarrierName,
    /** 更正前的物流运单号。 */
    String oldTrackingNo,
    /** 申请更正后的物流承运商名称。 */
    String newCarrierName,
    /** 申请更正后的物流运单号。 */
    String newTrackingNo,
    /** 本次业务操作的原因。 */
    String reason,
    /** 提交物流更正申请的用户 ID。 */
    Long requestedBy,
    /** 请求发起时间。 */
    LocalDateTime requestedAt,
    /** 作出物流更正审批决定的用户 ID。 */
    Long decidedBy,
    /** 审批决定时间。 */
    LocalDateTime decidedAt
) {
}
