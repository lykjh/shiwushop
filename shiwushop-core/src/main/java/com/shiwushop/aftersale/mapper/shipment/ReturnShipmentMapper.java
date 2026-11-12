package com.shiwushop.aftersale.mapper.shipment;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.aftersale.entity.shipment.ReturnShipment;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/** 维护售后退货运单和商家收件记录。 */
public interface ReturnShipmentMapper extends BaseMapper<ReturnShipment> {
    /** 按售后单查询买家填写的退货运单。 */
    @Select("SELECT * FROM return_shipments WHERE case_id=#{caseId}")
    ReturnShipment selectByCaseId(@Param("caseId") Long caseId);

    /** 只给尚未签收的退货运单登记收件人和收件时间。 */
    @Update("""
            UPDATE return_shipments SET received_at=#{now}, received_by_user_id=#{merchantId}
            WHERE case_id=#{caseId} AND received_at IS NULL
            """)
    int markReceived(@Param("caseId") Long caseId, @Param("merchantId") Long merchantId,
                     @Param("now") LocalDateTime now);
}
