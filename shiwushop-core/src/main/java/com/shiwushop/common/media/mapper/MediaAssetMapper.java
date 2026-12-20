package com.shiwushop.common.media.mapper;

import com.shiwushop.common.media.entity.MediaAsset;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Set;

/** 保存上传媒体的归属、用途、可用状态和文件存储键。 */
public interface MediaAssetMapper {
    /** 锁定并读取指定用户拥有的可用媒体。 */
    Long selectReadyOwnedForUpdate(@Param("mediaId") Long mediaId, @Param("userId") Long userId);

    /** 锁定并读取指定用户拥有的可用私有证照媒体。 */
    Long selectReadyCredentialOwnedForUpdate(@Param("mediaId") Long mediaId, @Param("userId") Long userId);

    /** 锁定并读取指定用户拥有的媒体状态。 */
    String selectOwnedStatusForUpdate(@Param("mediaId") Long mediaId, @Param("userId") Long userId);

    /** 登记上传媒体的用途、所有者和存储信息。 */
    int insert(MediaAsset asset);

    /** 按 ID 读取状态可用的媒体记录。 */
    MediaAsset selectReady(@Param("mediaId") Long mediaId);

    /** 以数据库的排序规则核对候选文件名，只返回已确认没有任何引用的原始文件名。 */
    Set<String> unreferencedKeys(@Param("keys") List<String> keys);
}
