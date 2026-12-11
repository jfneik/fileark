package com.fileark.core.model;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.Objects;

/** 文件元数据（未入库时 id 为 0） */
public record FileMeta(
        long id,
        Path path,
        long size,
        Instant mtime,
        String mimeType,
        Category category
) {

    public FileMeta {
        if (id < 0) {
            throw new IllegalArgumentException("id must be >= 0");
        }
        if (size < 0) {
            throw new IllegalArgumentException("size must be >= 0");
        }
        Objects.requireNonNull(path, "path");
    }

    /** 从磁盘读取文件元数据 */
    public static FileMeta of(Path file) {
        Objects.requireNonNull(file, "file");
        try {
            BasicFileAttributes attrs = Files.readAttributes(file, BasicFileAttributes.class);
            if (!attrs.isRegularFile()) {
                throw new FileArkException(ErrorCode.INVALID_PATH, "目标不是常规文件: " + file);
            }
            FileClassify.Detected detected = FileClassify.detect(file);
            return new FileMeta(0, file, attrs.size(), attrs.lastModifiedTime().toInstant(),
                    detected.mimeType(), detected.category());
        } catch (IOException e) {
            throw new FileArkException(ErrorCode.IO_ERROR, "读取文件元数据失败: " + file, e.getMessage(), e);
        }
    }
}
