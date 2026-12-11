package com.fileark.core.dedup;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.hash.FileHasher;
import com.fileark.core.model.FileMeta;
import com.fileark.core.scan.ScanListener;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 两阶段查重：先按大小+抽样分桶得疑似组，再全量 SHA-256 确认 */
public final class DuplicateDetector {

    public record SuspectedGroup(String sampleKey, List<FileMeta> members) {
    }

    public record ConfirmedGroup(String contentHash, List<FileMeta> members) {
    }

    public List<SuspectedGroup> findSuspected(List<FileMeta> files, ScanListener listener) {
        Map<Long, List<FileMeta>> bySize = new LinkedHashMap<>();
        for (FileMeta f : files) {
            if (f.size() > 0) {
                bySize.computeIfAbsent(f.size(), k -> new ArrayList<>()).add(f);
            }
        }
        Map<String, List<FileMeta>> bySample = new LinkedHashMap<>();
        int done = 0;
        for (List<FileMeta> bucket : bySize.values()) {
            if (bucket.size() < 2) {
                continue;
            }
            for (FileMeta f : bucket) {
                if (listener.cancelled()) {
                    throw new FileArkException(ErrorCode.SCAN_CANCELLED, "抽样已取消");
                }
                bySample.computeIfAbsent(FileHasher.sampleKey(f.path(), f.size()),
                        k -> new ArrayList<>()).add(f);
                listener.onProgress(f.path(), ++done);
            }
        }
        return bySample.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(e -> new SuspectedGroup(e.getKey(), sorted(e.getValue())))
                .toList();
    }

    public List<ConfirmedGroup> confirm(SuspectedGroup group, ScanListener listener) {
        Map<String, List<FileMeta>> byFull = new LinkedHashMap<>();
        for (FileMeta f : sorted(group.members())) {
            if (listener.cancelled()) {
                throw new FileArkException(ErrorCode.SCAN_CANCELLED, "确认已取消");
            }
            byFull.computeIfAbsent(FileHasher.fullSha256(f.path()), k -> new ArrayList<>()).add(f);
        }
        return byFull.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(e -> new ConfirmedGroup(e.getKey(), sorted(e.getValue())))
                .toList();
    }

    private static List<FileMeta> sorted(List<FileMeta> members) {
        return members.stream().sorted(Comparator.comparing(f -> f.path().toString())).toList();
    }
}
