package com.shiwushop.trade.service;

import com.shiwushop.trade.dto.shipment.correction.ShipmentCorrectionRequestDTO;
import com.shiwushop.trade.dto.shipment.correction.ShipmentCorrectionDecisionDTO;
import com.shiwushop.trade.dto.shipment.correction.ShipmentCorrectionStatus;
import com.shiwushop.trade.vo.shipment.correction.ShipmentCorrectionHistoryPageVO;
import com.shiwushop.trade.vo.shipment.correction.ShipmentCorrectionAdminPageVO;
import com.shiwushop.trade.vo.shipment.correction.ShipmentCorrectionRequestVO;

/** 管理运单更正申请、管理员审核和已生效历史。 */
public interface ShipmentCorrectionService {
    /** 按店铺、订单、运单、申请锁序提交，重复相同申请返回原申请。 */
    ShipmentCorrectionRequestVO request(Long userId, Long shopId, Long orderId, ShipmentCorrectionRequestDTO body);

    /** 针对指定包裹提交运单更正申请。 */
    ShipmentCorrectionRequestVO requestPackage(Long userId, Long shopId, Long orderId, Long shipmentId,
                                               ShipmentCorrectionRequestDTO body);

    /** 审核前按店铺、订单、运单、申请锁序核对当前店主及运单版本。 */
    ShipmentCorrectionRequestVO decide(Long userId, Long id, ShipmentCorrectionDecisionDTO body);

    /** 买家只能读取本人订单的已生效历史。 */
    ShipmentCorrectionHistoryPageVO buyerHistory(Long userId, Long orderId);

    /** 查询买家本人订单指定包裹的已生效更正历史。 */
    ShipmentCorrectionHistoryPageVO buyerPackageHistory(Long userId, Long orderId, Long shipmentId);

    /** 店主只能读取当前店铺订单的已生效历史。 */
    ShipmentCorrectionHistoryPageVO merchantHistory(Long userId, Long shopId, Long orderId);

    /** 由当前店主查询本店订单指定包裹的已生效更正历史。 */
    ShipmentCorrectionHistoryPageVO merchantPackageHistory(Long userId, Long shopId, Long orderId,
                                                           Long shipmentId);

    /** 当前店主仅可查看本店本订单申请的状态。 */
    ShipmentCorrectionRequestVO merchantRequest(Long userId, Long shopId, Long orderId, Long correctionId);

    /** 管理员按状态和 ID 游标读取更正申请。 */
    ShipmentCorrectionAdminPageVO adminList(ShipmentCorrectionStatus status, Long afterId, int size);
}
