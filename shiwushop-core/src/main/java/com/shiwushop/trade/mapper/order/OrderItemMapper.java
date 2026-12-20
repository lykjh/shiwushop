package com.shiwushop.trade.mapper.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.trade.entity.order.OrderItem;
import com.shiwushop.member.dto.RewardLine;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 读取订单明细、优惠分摊和会员权益核对所需的数据。 */
public interface OrderItemMapper extends BaseMapper<OrderItem> {
    int insertSaleItems(@Param("items") List<OrderItem> items);

    /** 查询订单项的优惠金额，按调用方身份选择是否返回承担方分摊。 */
    @Select("""
            SELECT a.order_item_id,a.activity_id,a.benefit_kind kind,a.amount discount_amount,
              IF(#{merchant},a.platform_amount,NULL) platform_amount,IF(#{merchant},a.merchant_amount,NULL) merchant_amount
            FROM order_promotion_allocations a JOIN order_items i ON i.id=a.order_item_id
            WHERE i.order_id=#{order} ORDER BY i.id,a.id
            """)
    List<com.shiwushop.trade.vo.order.OrderItemVO.Benefit> benefits(@Param("order") long order,
                                                                    @Param("merchant") boolean merchant);

    /** 按订单 ID 查询已保存的商品明细。 */
    List<OrderItem> selectForOrder(@Param("orderId") Long orderId);

    /** 按订单项读取实付、已退款金额及计算奖励所需的信息。 */
    @Select("""
            SELECT item.id AS order_item_id,COALESCE(item.payable_amount,item.line_amount) AS paid_amount,
              COALESCE((SELECT SUM(refunded.refund_amount) FROM after_sale_items refunded
                JOIN after_sale_cases sale ON sale.id=refunded.case_id
                WHERE refunded.order_item_id=item.id AND sale.status='REFUNDED'),0) AS refunded_amount
            FROM order_items item WHERE item.order_id=#{orderId} ORDER BY item.id
            """)
    List<RewardLine> rewardLines(Long orderId);
}
