package com.fileark.core.rule;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.model.FileMeta;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** 路径模板渲染，支持 {type}/{yyyy}/{MM}/{dd}/{name}/{ext}，禁止目录穿越 */
public final class PathTemplate {

    private static final DateTimeFormatter YYYY = DateTimeFormatter.ofPattern("yyyy");
    private static final DateTimeFormatter MM = DateTimeFormatter.ofPattern("MM");
    private static final DateTimeFormatter DD = DateTimeFormatter.ofPattern("dd");

    private PathTemplate() {
    }

    /** 渲染相对 baseDir 的目标目录 */
    public static Path renderDir(String template, Path baseDir, FileMeta file, Clock clock) {
        String rel = render(template, baseDir, file, clock);
        return baseDir.normalize().resolve(rel).normalize();
    }

    /** 渲染同目录新文件名（拒绝路径分隔符与上级引用） */
    public static String renderName(String template, FileMeta file, Clock clock) {
        if (template == null || template.isBlank()) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "文件名模板不能为空");
        }
        String rendered = fill(template, file, clock)
                .replace("{name}", fileName(file))
                .replace("{ext}", ext(file))
                .trim();
        if (rendered.isEmpty() || ".".equals(rendered) || "..".equals(rendered)
                || rendered.contains("/") || rendered.contains("\\") || rendered.indexOf('\0') >= 0) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "非法文件名模板结果: " + rendered);
        }
        try {
            Path p = Path.of(rendered);
            if (p.isAbsolute() || p.getRoot() != null || p.getNameCount() != 1) {
                throw new FileArkException(ErrorCode.INVALID_PATH, "非法文件名模板结果: " + rendered);
            }
        } catch (InvalidPathException e) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "非法文件名模板结果: " + rendered, e.getMessage(), e);
        }
        return rendered;
    }

    private static String render(String template, Path baseDir, FileMeta file, Clock clock) {
        if (template == null || template.isBlank()) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "目录模板不能为空");
        }
        String rel = fill(template, file, clock)
                .replace("{name}", fileName(file))
                .replace("{ext}", ext(file))
                .trim();
        Path relPath;
        try {
            relPath = Path.of(rel);
        } catch (InvalidPathException e) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "非法目录模板: " + template, e.getMessage(), e);
        }
        if (relPath.isAbsolute() || relPath.getRoot() != null) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "目录模板必须为相对路径: " + template);
        }
        for (Path part : relPath) {
            if ("..".equals(part.toString())) {
                throw new FileArkException(ErrorCode.INVALID_PATH, "模板包含非法上级引用: " + template);
            }
        }
        Path normBase = baseDir.toAbsolutePath().normalize();
        Path resolved = normBase.resolve(relPath).normalize();
        if (!resolved.startsWith(normBase) || resolved.equals(normBase)) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "模板渲染结果越界: " + template + " -> " + rel);
        }
        return normBase.relativize(resolved).toString();
    }

    private static String fill(String template, FileMeta file, Clock clock) {
        LocalDateTime t = LocalDateTime.now(clock);
        String type = file.category() == null ? "other" : file.category().name().toLowerCase();
        return template
                .replace("{type}", type)
                .replace("{yyyy}", t.format(YYYY))
                .replace("{MM}", t.format(MM))
                .replace("{dd}", t.format(DD));
    }

    private static String fileName(FileMeta file) {
        String name = file.path().getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String ext(FileMeta file) {
        String name = file.path().getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot) : "";
    }
}
