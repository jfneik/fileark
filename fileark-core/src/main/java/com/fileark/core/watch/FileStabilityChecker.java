package com.fileark.core.watch;

/** 新文件大小稳定性检查。 */
public final class FileStabilityChecker {

    private final long settleMillis;

    public FileStabilityChecker(long settleMillis) {
        this.settleMillis = settleMillis;
    }

    public FileStabilityChecker() {
        this(200);
    }

    public boolean isStable(java.nio.file.Path p) {
        try {
            long first = java.nio.file.Files.size(p);
            Thread.sleep(settleMillis);
            if (!java.nio.file.Files.isRegularFile(p)) {
                return false;
            }
            long second = java.nio.file.Files.size(p);
            return first == second && second > 0 && java.nio.file.Files.isReadable(p);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
