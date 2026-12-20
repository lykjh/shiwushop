package com.shiwushop.merchant.mapper.application;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.merchant.entity.application.MerchantApplication;
import com.shiwushop.merchant.entity.application.MerchantApplicationDocument;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 持久化入驻申请各版本关联的私有资质证照。 */
public interface MerchantApplicationDocumentMapper extends BaseMapper<MerchantApplicationDocument> {
    @Select("""
            <script>
            SELECT application_id, application_version, document_type, media_id, valid_until
            FROM merchant_application_documents
            WHERE (application_id, application_version) IN
            <foreach collection="page" item="row" open="(" separator="," close=")">
                (#{row.id}, #{row.version})
            </foreach>
            ORDER BY application_id, id
            </script>
            """)
    List<MerchantApplicationDocument> forVersions(@Param("page") List<MerchantApplication> page);
}
