package com.fileark.core.execute;

import java.util.List;

/** 撤销日志载荷（createdDirs 仅 MOVE 使用）。 */
public record UndoPayload(String src, String dst, String quarantinePath, List<String> createdDirs) {
}
