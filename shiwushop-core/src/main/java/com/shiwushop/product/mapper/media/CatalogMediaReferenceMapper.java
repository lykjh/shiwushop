package com.shiwushop.product.mapper.media;

import com.shiwushop.common.media.PublicMediaReference;
import org.apache.ibatis.annotations.Param;

/** 查询商城商品、店铺、品牌与评价中媒体的公开引用。 */
public interface CatalogMediaReferenceMapper extends PublicMediaReference {
    /** 检查指定媒体是否被符合公开条件的商城对象引用。 */
    @Override
    boolean isPubliclyReferenced(@Param("mediaId") Long mediaId);
}
