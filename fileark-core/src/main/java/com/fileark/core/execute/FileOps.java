package com.fileark.core.execute;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

/** 文件系统操作抽象。 */
public interface FileOps {

    boolean exists(Path path);

    long size(Path path) throws IOException;

    FileTime mtime(Path path) throws IOException;

    /** 移动文件；目标存在时抛 IOException。 */
    void move(Path src, Path dst) throws IOException;

    /** 递归创建目录，返回新建的目录列表。 */
    List<Path> mkdirs(Path dir) throws IOException;

    boolean deleteDirIfEmpty(Path dir) throws IOException;

    long usableSpace(Path root);
}
