package com.fileark.core.port;

import com.fileark.core.model.FileMeta;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** 文件索引仓储。 */
public interface FileRepository {

    List<FileMeta> insertAll(long scanId, List<FileMeta> entries);

    List<FileMeta> byScan(long scanId);

    Optional<FileMeta> findById(long id);

    void updateSampleHash(long id, String sampleKey);

    void updateContentHash(long id, String sha256);

    void markSkipped(long id, String reason);

    /** 查找 path+size+mtime 匹配的历史内容哈希。 */
    Optional<String> findReusableContentHash(String path, long size, Instant mtime);

    /** 预取跨历史扫描的已知内容哈希。 */
    List<KnownHash> allKnownHashes();

    record KnownHash(String path, long size, Instant mtime, String hash) {
        public String tripleKey() {
            return path + "|" + size + "|" + mtime;
        }
    }
}
