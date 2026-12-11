package com.fileark.core.model;

import java.util.Locale;

/** 文件分类 */
public enum Category {
    IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, CODE, OTHER;

    public static Category fromMime(String mime) {
        if (mime == null || mime.isBlank()) {
            return OTHER;
        }
        String normalized = normalizeMime(mime);
        if (normalized.startsWith("image/")) {
            return IMAGE;
        }
        if (normalized.startsWith("video/")) {
            return VIDEO;
        }
        if (normalized.startsWith("audio/")) {
            return AUDIO;
        }
        if (normalized.startsWith("text/")) {
            return isCodeTextMime(normalized) ? CODE : DOCUMENT;
        }
        if (normalized.startsWith("application/vnd.openxmlformats-officedocument.")
                || normalized.startsWith("application/vnd.oasis.opendocument.")) {
            return DOCUMENT;
        }
        return switch (normalized) {
            case "application/pdf", "application/msword", "application/rtf",
                 "application/vnd.ms-excel", "application/vnd.ms-powerpoint" -> DOCUMENT;
            case "application/zip", "application/gzip", "application/x-gzip",
                 "application/x-tar", "application/x-7z-compressed",
                 "application/x-rar-compressed", "application/vnd.rar",
                 "application/java-archive", "application/x-bzip2",
                 "application/x-xz", "application/zstd" -> ARCHIVE;
            case "application/json", "application/javascript", "application/x-javascript",
                 "application/xml", "application/x-sh", "application/x-yaml",
                 "application/toml", "application/sql" -> CODE;
            default -> OTHER;
        };
    }

    private static String normalizeMime(String mime) {
        int semi = mime.indexOf(';');
        String base = semi >= 0 ? mime.substring(0, semi) : mime;
        return base.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isCodeTextMime(String mime) {
        return mime.contains("java") || mime.contains("script")
                || mime.contains("python") || mime.contains("xml") || mime.contains("html")
                || mime.contains("json") || mime.contains("css") || mime.contains("csv")
                || mime.contains("yaml") || mime.contains("sql")
                || mime.startsWith("text/x-c") || mime.equals("text/x-go") || mime.equals("text/x-rust");
    }
}
