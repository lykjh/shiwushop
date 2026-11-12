package com.shiwushop.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.payment.entity.PaymentBill;
import org.apache.ibatis.annotations.*;

import java.time.LocalDate;

/** 保存渠道账单文件和账单日的元数据。 */
public interface PaymentBillMapper extends BaseMapper<PaymentBill> {
    /** 按渠道、应用、商户和日期查询当日交易账单记录。 */
    @Select("SELECT * FROM payment_bills WHERE channel=#{channel} AND app_id=#{appId} AND seller_id=#{sellerId} AND bill_type='trade' AND bill_date=#{date}")
    PaymentBill findDaily(@Param("channel") String channel, @Param("appId") String appId,
                          @Param("sellerId") String sellerId, @Param("date") LocalDate date);
}
