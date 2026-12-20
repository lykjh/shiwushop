package com.shiwushop.aftersale.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.aftersale.entity.AfterSaleItem;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;

/** 查询售后涉及的订单项，并核对已占用和已退款件数。 */
public interface AfterSaleItemMapper extends BaseMapper<AfterSaleItem> {
    /** 查询指定订单项累计退款成功的件数，供锁内核算。 */
    record RefundedQuantity(Long orderItemId, long quantity) {}

    List<RefundedQuantity> refundedQuantitiesForUpdate(@Param("caseId") Long caseId);

    List<AfterSaleItem> selectForCase(@Param("caseId") Long caseId);

    /** 按案和明细 ID 排序，只取列表实际展示的字段。 */
    List<AfterSaleItem> selectForPage(@Param("caseIds") List<Long> caseIds);

    /** 一次读取该订单仍占用可退件数和金额区间的售后明细。 */
    @Select("""
            SELECT i.order_item_id, i.quantity, i.unit_allocation, i.source_kind, i.source_shipment_id
            FROM after_sale_items i JOIN after_sale_cases c ON c.id=i.case_id
            WHERE c.order_id=#{orderId} AND c.status NOT IN ('REJECTED','CLOSED')
            ORDER BY i.order_item_id, i.id
            """)
    List<AfterSaleItem> reservations(@Param("orderId") Long orderId);

    int insertLines(@Param("caseId") Long caseId, @Param("lines") List<AfterSaleItem> lines);

    /** 汇总订单当前被售后占用的退款金额。 */
    BigDecimal reservedAmount(@Param("orderId") Long orderId);
}
