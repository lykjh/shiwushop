package com.shiwushop.common.media;

/** 由业务模块判断媒体是否存在公开引用。 */
public interface PublicMediaReference {
    /** 判断图片是否被可公开浏览的商品、店铺、品牌或评价引用。 */
    boolean isPubliclyReferenced(Long mediaId);
}
