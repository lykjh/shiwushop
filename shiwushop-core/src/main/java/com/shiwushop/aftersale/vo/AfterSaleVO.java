package com.shiwushop.aftersale.vo;

import com.shiwushop.merchant.vo.shop.ReturnDestinationVO;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * @param id 售后申请 ID
 * @param orderId 订单 ID
 * @param type 售后申请的类型代码
 * @param status 售后申请当前的状态
 * @param reason 售后申请此次处理或状态变化的原因
 * @param refundAmount 当前申请或渠道确认的退款金额，单位为元
 * @param requestedAt 申请发起的时间
 * @param finishedAt 业务处理结束的时间
 * @param reviewReason 审核意见或拒绝原因
 * @param items 当前返回的明细列表
 * @param returnShipment 买家寄回商品时填写的退货运单
 * @param refund 关联的退款记录
 * @param returnDestination 退货时应使用的收件信息
 */
public record AfterSaleVO(
    /** 当前记录 ID。 */
    Long id,
    /** 关联订单 ID。 */
    Long orderId,
    /** 售后类型：REFUND_ONLY 仅退款、RETURN_REFUND 退货退款。 */
    String type,
    /** 售后单状态，取值见 AfterSaleStatus。 */
    String status,
    /** 买家申请售后的原因。 */
    String reason,
    /** 本次售后申请的现金退款金额，单位元。 */
    BigDecimal refundAmount,
    /** 请求发起时间。 */
    LocalDateTime requestedAt,
    /** 业务处理结束时间。 */
    LocalDateTime finishedAt,
    /** 审核意见。 */
    String reviewReason,
    /** 当前对象的明细列表。 */
    List<Item> items,
    /** 售后退货物流信息。 */
    ReturnInfo returnShipment,
    /** 本次售后的退款尝试信息。 */
    RefundInfo refund,
    /** 售后使用的退货地址快照。 */
    ReturnDestinationVO returnDestination
) {
    /**
     * @param orderItemId 订单明细项 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param refundAmount 当前申请或渠道确认的退款金额，单位为元
     */
    public record Item(
        /** 关联订单明细 ID。 */
        Long orderItemId,
        /** 商品件数。 */
        Integer quantity,
        /** 本次售后申请的现金退款金额，单位元。 */
        BigDecimal refundAmount
    ) {
    }

    /**
     * @param carrierName 运单上的承运商名称
     * @param trackingNo 承运商提供的物流单号
     * @param sentAt 验证码或消息的发送时间
     * @param receivedAt 物流记录确认收件的时间
     */
    public record ReturnInfo(
        /** 物流承运商名称。 */
        String carrierName,
        /** 物流运单号。 */
        String trackingNo,
        /** 买家提交退货物流的时间。 */
        LocalDateTime sentAt,
        /** 商家确认收到退货的时间。 */
        LocalDateTime receivedAt
    ) {
    }

    /**
     * @param status 退款当前的状态
     * @param outRequestNo 提交给支付渠道的商户退款请求号
     * @param requestedAt 申请发起的时间
     * @param resolvedAt 对账差异或业务异常被处理完成的时间
     */
    public record RefundInfo(
        /** 退款尝试状态，取值见 RefundAttemptStatus。 */
        String status,
        /** 本系统提交给支付渠道的退款请求号。 */
        String outRequestNo,
        /** 请求发起时间。 */
        LocalDateTime requestedAt,
        /** 处理结果确认时间。 */
        LocalDateTime resolvedAt
    ) {
    }
}
