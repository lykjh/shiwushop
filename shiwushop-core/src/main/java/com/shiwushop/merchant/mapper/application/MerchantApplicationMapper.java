package com.shiwushop.merchant.mapper.application;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.merchant.entity.application.MerchantApplication;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 持久化商家入驻申请及其审核状态。 */
public interface MerchantApplicationMapper extends BaseMapper<MerchantApplication> {
    /** 按 ID 加锁读取商家入驻申请。 */
    @Select("SELECT * FROM merchant_applications WHERE id = #{id} FOR UPDATE")
    MerchantApplication selectForUpdate(@Param("id") Long id);
}
