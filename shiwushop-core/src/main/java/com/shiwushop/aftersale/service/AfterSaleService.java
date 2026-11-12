package com.shiwushop.aftersale.service;

import com.shiwushop.aftersale.dto.AfterSaleCreateDTO;
import com.shiwushop.aftersale.dto.AfterSaleReviewDTO;
import com.shiwushop.aftersale.dto.ReturnReceiptDTO;
import com.shiwushop.aftersale.dto.ReturnShipmentDTO;
import com.shiwushop.aftersale.vo.AfterSaleVO;
import com.shiwushop.aftersale.vo.AfterSaleSliceVO;
import com.shiwushop.aftersale.vo.AfterSaleTimelineVO;

/** 处理买家的售后申请、退货，以及商家和平台的审核与退款。 */
public interface AfterSaleService {
    /** 已锁定并确认归属的零现金订单，取消未发货的剩余商品。 */
    void cancelUnshippedZeroCash(com.shiwushop.trade.entity.order.Order order,
                                 java.util.List<com.shiwushop.trade.entity.order.OrderItem> orderItems);

    /** 已锁定的失败团订单同事务登记系统全退责任，返回售后案 ID。 */
    Long prepareFailedGroupRefund(com.shiwushop.trade.entity.order.Order order,
                                  java.util.List<com.shiwushop.trade.entity.order.OrderItem> orderItems);

    /** 提交支付事实后，按系统售后案发起可重放的渠道退款。 */
    void refundFailedGroup(Long caseId);

    /** 买家凭幂等键对已购订单项创建售后申请。 */
    AfterSaleVO create(Long buyerId, Long orderId, String requestKey, AfterSaleCreateDTO request);

    /** 按游标列出买家指定订单的售后申请。 */
    AfterSaleSliceVO buyerList(Long buyerId, Long orderId, Long beforeId, int size);

    /** 按状态和游标列出商家店铺的售后申请。 */
    AfterSaleSliceVO merchantList(Long merchantId, Long shopId, Long beforeId, String status, int size);

    /** 买家查看本人售后申请详情。 */
    AfterSaleVO buyerDetail(Long buyerId, Long caseId);

    /** 管理员查看售后申请详情。 */
    AfterSaleVO adminDetail(Long adminId, Long caseId);

    /** 商家查看所属店铺售后申请详情。 */
    AfterSaleVO merchantDetail(Long merchantId, Long shopId, Long caseId);

    /** 买家按审计 ID 游标查看本人售后业务时间线。 */
    AfterSaleTimelineVO buyerTimeline(Long buyerId, Long caseId, Long beforeId, int size);

    /** 店主按审计 ID 游标查看本店售后业务时间线。 */
    AfterSaleTimelineVO merchantTimeline(Long merchantId, Long shopId, Long caseId, Long beforeId, int size);

    /** 商家审核买家的售后申请。 */
    AfterSaleVO review(Long merchantId, Long shopId, Long caseId, AfterSaleReviewDTO request);

    /** 买家撤销尚未寄回或发起退款的售后。 */
    AfterSaleVO withdraw(Long buyerId, Long caseId);

    /** 买家登记退货物流信息。 */
    AfterSaleVO sendReturn(Long buyerId, Long caseId, ReturnShipmentDTO request);

    /** 商家登记退货签收情况。 */
    AfterSaleVO receiveReturn(Long merchantId, Long shopId, Long caseId, ReturnReceiptDTO request);

    /** 商家为符合条件的申请发起退款。 */
    AfterSaleVO refund(Long merchantId, Long shopId, Long caseId);

    /** 主动查询网关并同步一笔退款的最新状态。 */
    AfterSaleVO syncRefund(Long merchantId, Long shopId, Long caseId);

    /** 后台任务重查网关结果未知的退款尝试。 */
    void reconcileUnknown();
}
