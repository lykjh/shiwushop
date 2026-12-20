package com.shiwushop.common.media;

import com.shiwushop.common.media.mapper.MediaAssetMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class MediaOrphanCleanup {
    /** 受清理器管理的图片文件名格式：UUID 加 png 或 jpg 扩展名。 */
    private static final int BATCH_SIZE = 256;
    private static final Pattern STORED_IMAGE = Pattern.compile(
            "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\\.(png|jpg)");
    /** 保存上传媒体的归属、用途、可用状态和文件存储键。 */
    private final MediaAssetMapper assets;

    /** 本地上传媒体的存储根目录，默认 ./local-data/media。 */
    @Value("${shop.media.root:./local-data/media}")
    private String storageRoot;
    /** 清理孤立媒体前保留文件的时长，单位为小时，默认 24。 */
    @Value("${shop.media.orphan-retention-hours:24}")
    private long retentionHours;

    /** 清理超过保留期且无数据库记录的图片和上传临时文件；数据库核对失败时保留文件。 */
    @Scheduled(initialDelayString = "${shop.media.cleanup-delay-ms:86400000}",
            fixedDelayString = "${shop.media.cleanup-delay-ms:86400000}")
    public void clean() {
        if (retentionHours < 24) {
            log.warn("图片残留文件保留时间必须至少 24 小时");
            return;
        }
        Path root = Path.of(storageRoot).toAbsolutePath().normalize();
        if (!Files.exists(root))
            return;
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            log.warn("图片目录不可扫描");
            return;
        }
        Instant cutoff = Instant.now().minus(retentionHours, ChronoUnit.HOURS);
        int deleted = 0;
        var candidates = new ArrayList<String>(BATCH_SIZE);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(root)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (name.endsWith(".tmp") && (name.startsWith("source-") || name.startsWith("upload-"))) {
                    deleted += deleteOldFile(file, cutoff);
                    continue;
                }
                if (!STORED_IMAGE.matcher(name).matches() || !oldRegularFile(file, cutoff))
                    continue;
                candidates.add(name);
                if (candidates.size() == BATCH_SIZE) {
                    deleted += deleteOrphans(root, candidates, cutoff);
                    candidates.clear();
                }
            }
            if (!candidates.isEmpty())
                deleted += deleteOrphans(root, candidates, cutoff);
        } catch (IOException | DirectoryIteratorException e) {
            log.warn("图片目录扫描失败 type={}", e.getClass().getSimpleName());
        }
        if (deleted > 0)
            log.info("图片残留文件清理完成 deleted={}", deleted);
    }

    private int deleteOrphans(Path root, List<String> candidates, Instant cutoff) {
        // 只操作扫描到的文件，查询失败时整批保留。删除前重新检查，避免处理已被替换的新文件。
        var orphans = assets.unreferencedKeys(candidates);
        int deleted = 0;
        for (String name : candidates) {
            if (orphans.contains(name))
                deleted += deleteOldFile(root.resolve(name), cutoff);
        }
        return deleted;
    }

    private static boolean oldRegularFile(Path file, Instant cutoff) {
        try {
            var attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attrs.isRegularFile() && attrs.lastModifiedTime().toInstant().isBefore(cutoff);
        } catch (IOException e) {
            log.warn("图片残留文件检查失败 name={} type={}", file.getFileName(), e.getClass().getSimpleName());
            return false;
        }
    }

    private static int deleteOldFile(Path file, Instant cutoff) {
        try {
            return oldRegularFile(file, cutoff) && Files.deleteIfExists(file) ? 1 : 0;
        } catch (IOException e) {
            log.warn("图片残留文件清理失败 name={} type={}", file.getFileName(), e.getClass().getSimpleName());
            return 0;
        }
    }
}
