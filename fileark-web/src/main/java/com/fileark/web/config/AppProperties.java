package com.fileark.web.config;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** 应用配置（app.*，支持 ~ 路径展开） */
@ConfigurationProperties("app")
public record AppProperties(
        String dbPath,
        String quarantineDir,
        long retentionDays,
        int hashConcurrency,
        Boolean autoOpenBrowser
) {
    public AppProperties {
        if (dbPath == null || dbPath.isBlank()) {
            dbPath = "~/.fileark/fileark.db";
        }
        if (quarantineDir == null || quarantineDir.isBlank()) {
            quarantineDir = "~/.fileark/quarantine";
        }
        if (retentionDays <= 0) {
            retentionDays = 30;
        }
        if (hashConcurrency <= 0) {
            hashConcurrency = 64;
        }
        if (autoOpenBrowser == null) {
            autoOpenBrowser = true;
        }
    }

    /** 展开 ~ / ~/ / ~\ 为用户主目录 */
    public static Path expand(String path) {
        if (path == null || path.isBlank()) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "路径不能为空");
        }
        String trimmed = path.trim();
        String home = System.getProperty("user.home");
        String expanded;
        if (trimmed.equals("~")) {
            expanded = home;
        } else if (trimmed.startsWith("~/") || trimmed.startsWith("~\\")) {
            expanded = home + trimmed.substring(1);
        } else {
            expanded = trimmed;
        }
        try {
            return Path.of(expanded);
        } catch (InvalidPathException e) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "非法路径: " + path, e.getMessage(), e);
        }
    }
}
