package com.fileark.core.quarantine;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.execute.FileOps;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** 安全区管理：隔离、恢复与到期清除 */
public final class QuarantineManager {

    private final Path quarantineDir;
    private final FileOps fileOps;
    private final Clock clock;
    private final long retentionDays;

    public QuarantineManager(Path quarantineDir, FileOps fileOps, Clock clock, long retentionDays) {
        this.quarantineDir = quarantineDir;
        this.fileOps = fileOps;
        this.clock = clock;
        this.retentionDays = retentionDays;
    }

    /** 移入安全区并返回隔离路径（调用方须先写撤销日志） */
    public Path admit(Path src) {
        try {
            fileOps.mkdirs(quarantineDir);
            Path target = quarantineDir.resolve(UUID.randomUUID() + extOf(src));
            fileOps.move(src, target);
            return target;
        } catch (IOException e) {
            throw new FileArkException(ErrorCode.IO_ERROR, "移入安全区失败: " + src, e.getMessage(), e);
        }
    }

    /** 恢复隔离文件到原路径 */
    public void restore(QuarantineItem item) {
        if (item.purged()) {
            throw new FileArkException(ErrorCode.QUARANTINE_CONFLICT, "隔离记录已清除: " + item.id());
        }
        Path quarantined = ensureInsideQuarantine(Path.of(item.quarantinePath()));
        Path original = Path.of(item.originalPath());
        for (Path part : original) {
            if ("..".equals(part.toString())) {
                throw new FileArkException(ErrorCode.INVALID_PATH, "原路径非法: " + original);
            }
        }
        if (!fileOps.exists(quarantined)) {
            throw new FileArkException(ErrorCode.QUARANTINE_CONFLICT, "隔离文件已不存在: " + item.quarantinePath());
        }
        if (fileOps.exists(original)) {
            throw new FileArkException(ErrorCode.TARGET_CONFLICT, "原路径已被占用，无法恢复: " + original);
        }
        try {
            if (original.getParent() != null) {
                fileOps.mkdirs(original.getParent());
            }
            fileOps.move(quarantined, original);
        } catch (IOException e) {
            throw new FileArkException(ErrorCode.IO_ERROR, "恢复失败: " + original, e.getMessage(), e);
        }
    }

    public void purgePhysically(QuarantineItem item) {
        Path quarantined = ensureInsideQuarantine(Path.of(item.quarantinePath()));
        try {
            Files.deleteIfExists(quarantined);
        } catch (IOException e) {
            throw new FileArkException(ErrorCode.IO_ERROR, "彻底删除失败: " + item.quarantinePath(), e.getMessage(), e);
        }
    }

    public boolean expired(QuarantineItem item) {
        return Instant.now(clock).isAfter(item.purgeAfter());
    }

    public Instant purgeAfter(Instant now) {
        return now.plus(Duration.ofDays(retentionDays));
    }

    public Path dir() {
        return quarantineDir;
    }

    private Path ensureInsideQuarantine(Path candidate) {
        Path base = quarantineDir.toAbsolutePath().normalize();
        Path norm = candidate.toAbsolutePath().normalize();
        if (!norm.startsWith(base) || norm.equals(base)) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "路径超出安全区目录: " + candidate);
        }
        return norm;
    }

    private static String extOf(Path src) {
        String name = src.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot) : "";
    }
}
