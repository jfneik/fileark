package com.fileark.core.execute;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;

/** 本地文件系统操作实现 */
public final class FsFileOps implements FileOps {

    @Override
    public boolean exists(Path path) {
        return path != null && Files.exists(path, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public long size(Path path) throws IOException {
        return Files.size(path);
    }

    @Override
    public FileTime mtime(Path path) throws IOException {
        return Files.getLastModifiedTime(path);
    }

    @Override
    public void move(Path src, Path dst) throws IOException {
        // ATOMIC_MOVE 在 Unix 上会覆盖已有目标，显式拦截以保证绝不覆盖
        if (Files.exists(dst, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(dst.toString());
        }
        try {
            Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(src, dst);
        }
    }

    @Override
    public List<Path> mkdirs(Path dir) throws IOException {
        List<Path> created = new ArrayList<>();
        if (dir == null || Files.exists(dir)) {
            return created;
        }
        Path parent = dir.getParent();
        while (parent != null && !Files.exists(parent)) {
            created.add(0, parent);
            parent = parent.getParent();
        }
        Files.createDirectories(dir);
        created.add(dir);
        return created;
    }

    @Override
    public boolean deleteDirIfEmpty(Path dir) throws IOException {
        if (dir != null && Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            try (var stream = Files.newDirectoryStream(dir)) {
                if (stream.iterator().hasNext()) {
                    return false;
                }
            }
            Files.delete(dir);
            return true;
        }
        return false;
    }

    @Override
    public long usableSpace(Path root) {
        return root == null ? 0L : root.toFile().getUsableSpace();
    }
}
