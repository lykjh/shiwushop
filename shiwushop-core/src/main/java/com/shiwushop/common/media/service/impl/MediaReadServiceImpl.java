package com.shiwushop.common.media.service.impl;

import com.shiwushop.common.auth.AccountSecurity;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.media.PublicMediaReference;
import com.shiwushop.common.media.entity.MediaAsset;
import com.shiwushop.common.media.mapper.MediaAssetMapper;
import com.shiwushop.common.media.service.MediaReadService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 图片读取只负责访问授权和文件校验，上传时的解码与落盘由 MediaServiceImpl 负责。 */
@Service
@RequiredArgsConstructor
public class MediaReadServiceImpl implements MediaReadService {
    /** 可读取图片的大小上限，单位为字节（10 MiB）。 */
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    /** 保存上传媒体的归属、用途、可用状态和文件存储键。 */
    private final MediaAssetMapper assets;
    /** 由业务模块判断媒体是否存在公开引用。 */
    private final PublicMediaReference publicReferences;
    /** 公共设施只请求权限判断。 */
    private final AccountSecurity accounts;

    /** 本地上传媒体的存储根目录，默认 ./local-data/media。 */
    @Value("${shop.media.root:./local-data/media}")
    private String storageRoot;

    /**
     * 上传者可读取本人有效图片；其他用户仅可读取公开业务对象引用的图片。
     * 校验存储键、路径和实际文件后返回资源及缓存标识。
     */
    @Override
    public ImageFile read(Long mediaId, Long currentUserId) {
        return read(mediaId, currentUserId, null);
    }

    /** 管理端仅能读取私有资质；管理员身份在本层再次核验。 */
    @Override
    public ImageFile readCredentialForReview(Long mediaId, Long reviewerId) {
        accounts.requireAdmin(reviewerId);
        return read(mediaId, reviewerId, "CREDENTIAL");
    }

    @Override
    public ImageFile readProductImageForReview(Long mediaId, Long reviewerId) {
        accounts.requireAdmin(reviewerId);
        return read(mediaId, reviewerId, "PUBLIC");
    }

    private ImageFile read(Long mediaId, Long currentUserId, String reviewPurpose) {
        if (mediaId == null || mediaId <= 0)
            throw new BusinessException(404, "图片不存在");
        MediaAsset asset = assets.selectReady(mediaId);
        if (asset == null)
            throw new BusinessException(404, "图片不存在");
        boolean review = reviewPurpose != null;
        if (review && !reviewPurpose.equals(asset.getPurpose()))
            throw new BusinessException(404, "图片不存在");
        boolean owner = currentUserId != null && currentUserId.equals(asset.getUploadedByUserId());
        if (owner)
            accounts.checkActive(currentUserId);
        // 非上传者只能读取已被公开商品、店铺、品牌或评价引用的图片。
        if (!owner && !review && ("CREDENTIAL".equals(asset.getPurpose()) || !publicReferences.isPubliclyReferenced(mediaId)))
            throw new BusinessException(404, "图片不存在");
        if (!asset.getStorageKey().matches("[0-9a-fA-F-]{36}\\.(png|jpg)"))
            throw new BusinessException(503, "图片暂时无法读取");
        Path root = Path.of(storageRoot).toAbsolutePath().normalize();
        Path path = root.resolve(asset.getStorageKey()).normalize();
        if (!path.getParent().equals(root))
            throw new BusinessException(503, "图片暂时无法读取");
        try {
            long size = Files.size(path);
            if (!Files.isRegularFile(path) || Files.isSymbolicLink(path)
                    || size == 0 || size > MAX_BYTES)
                throw new BusinessException(503, "图片暂时无法读取");
            // 文件名由上传时生成且不再修改，可作为条件请求的版本标识。
            return new ImageFile(new FileSystemResource(path), asset.getMimeType(), owner || review, asset.getStorageKey());
        } catch (IOException e) {
            throw new BusinessException(503, "图片暂时无法读取", e);
        }
    }
}
