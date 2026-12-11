package com.fileark.core.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fileark.core.dedup.DuplicateDetector;
import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.hash.FileHasher;
import com.fileark.core.model.FileMeta;
import com.fileark.core.port.DuplicateStore;
import com.fileark.core.port.FileRepository;
import com.fileark.core.port.ScanStore;
import com.fileark.core.port.SettingsStore;
import com.fileark.core.scan.Exclusions;
import com.fileark.core.scan.FileScanner;
import com.fileark.core.scan.ScanListener;
import com.fileark.core.scan.ScanStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

/** 扫描编排器：遍历索引、抽样分桶、并发全量哈希确认 */
public final class ScanOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(ScanOrchestrator.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ScanStore scanStore;
    private final FileRepository fileRepository;
    private final DuplicateStore duplicateStore;
    private final DuplicateDetector detector;
    private final ExecutorService hashPool;
    private final int hashConcurrency;
    private final SettingsStore settingsStore;

    public ScanOrchestrator(ScanStore scanStore, FileRepository fileRepository,
                            DuplicateStore duplicateStore, DuplicateDetector detector,
                            ExecutorService hashPool, int hashConcurrency,
                            SettingsStore settingsStore) {
        this.scanStore = scanStore;
        this.fileRepository = fileRepository;
        this.duplicateStore = duplicateStore;
        this.detector = detector;
        this.hashPool = hashPool;
        this.hashConcurrency = Math.max(1, hashConcurrency);
        this.settingsStore = settingsStore;
    }

    public long createScan(Path root) {
        return scanStore.create(root.toString());
    }

    public void runScan(long scanId, Path root, ScanEventListener listener) {
        try {
            listener.onPhase("SCANNING");
            Set<String> names = new HashSet<>(Exclusions.defaults().dirNames());
            String custom = settingsStore.get("scan.excludes").orElse("");
            for (String n : custom.split(",")) {
                if (!n.isBlank()) {
                    names.add(n.trim());
                }
            }
            ScanListener bridge = new ScanListener() {
                @Override
                public void onProgress(Path current, int count) {
                    listener.onProgress(count, current.toString());
                }

                @Override
                public boolean cancelled() {
                    return listener.cancelled();
                }
            };
            List<Path> paths = new FileScanner(new Exclusions(names)).collect(root, bridge);

            List<FileMeta> metas = new ArrayList<>(paths.size());
            for (Path p : paths) {
                if (listener.cancelled()) {
                    throw new FileArkException(ErrorCode.SCAN_CANCELLED, "扫描已取消");
                }
                try {
                    metas.add(FileMeta.of(p));
                } catch (FileArkException e) {
                    log.warn("跳过读取失败文件: {} ({})", p, e.getMessage());
                }
            }
            // 预取已知哈希，按 path|size|mtime 内存复用
            Map<String, String> knownHashes = new HashMap<>();
            for (FileRepository.KnownHash k : fileRepository.allKnownHashes()) {
                knownHashes.put(k.tripleKey(), k.hash());
            }
            metas = fileRepository.insertAll(scanId, metas);

            listener.onPhase("SUSPECTING");
            List<DuplicateDetector.SuspectedGroup> suspected = detector.findSuspected(metas, bridge);
            listener.onSuspectedGroups(suspected.size());
            List<Long> suspectedIds = new ArrayList<>();
            for (DuplicateDetector.SuspectedGroup g : suspected) {
                suspectedIds.add(duplicateStore.createGroup(scanId, g.sampleKey(),
                        DuplicateStore.GroupStatus.SUSPECTED, ids(g.members())));
            }

            listener.onPhase("CONFIRMING");
            AtomicLong reused = new AtomicLong();
            long reclaimable = 0;
            int confirmedGroups = 0;
            for (int i = 0; i < suspected.size(); i++) {
                if (listener.cancelled()) {
                    scanStore.updateStatus(scanId, ScanStatus.CANCELLED,
                            stats(metas.size(), confirmedGroups, reclaimable, reused.get()));
                    listener.onPhase("CANCELLED");
                    return;
                }
                List<DuplicateDetector.ConfirmedGroup> confirmed =
                        confirmInParallel(suspected.get(i), knownHashes, reused, listener);
                for (DuplicateDetector.ConfirmedGroup cg : confirmed) {
                    duplicateStore.createGroup(scanId, cg.contentHash(),
                            DuplicateStore.GroupStatus.CONFIRMED, ids(cg.members()));
                    confirmedGroups++;
                    reclaimable += (cg.members().size() - 1L) * cg.members().getFirst().size();
                }
                duplicateStore.deleteGroup(suspectedIds.get(i));
                listener.onGroupConfirmed(i + 1, suspected.size(), confirmed.size());
            }

            scanStore.updateStatus(scanId, ScanStatus.DONE,
                    stats(metas.size(), confirmedGroups, reclaimable, reused.get()));
            listener.onPhase("DONE");
        } catch (FileArkException e) {
            if (e.code() == ErrorCode.SCAN_CANCELLED) {
                scanStore.updateStatus(scanId, ScanStatus.CANCELLED, null);
                listener.onPhase("CANCELLED");
            } else {
                scanStore.updateStatus(scanId, ScanStatus.FAILED, errorStats(e));
                listener.onPhase("FAILED");
                throw e;
            }
        } catch (RuntimeException e) {
            scanStore.updateStatus(scanId, ScanStatus.FAILED, errorStats(e));
            listener.onPhase("FAILED");
            throw e;
        }
    }

    private List<DuplicateDetector.ConfirmedGroup> confirmInParallel(
            DuplicateDetector.SuspectedGroup group, Map<String, String> knownHashes,
            AtomicLong reused, ScanEventListener listener) {
        Semaphore permits = new Semaphore(hashConcurrency);
        List<Future<String>> futures = new ArrayList<>();
        for (FileMeta m : group.members()) {
            futures.add(hashPool.submit(() -> {
                if (listener.cancelled()) {
                    throw new FileArkException(ErrorCode.SCAN_CANCELLED, "扫描已取消");
                }
                String known = knownHashes.get(m.path() + "|" + m.size() + "|" + m.mtime());
                if (known != null) {
                    reused.incrementAndGet();
                    return known;
                }
                permits.acquire();
                try {
                    if (listener.cancelled()) {
                        throw new FileArkException(ErrorCode.SCAN_CANCELLED, "扫描已取消");
                    }
                    return FileHasher.fullSha256(m.path());
                } finally {
                    permits.release();
                }
            }));
        }
        Map<String, List<FileMeta>> byDigest = new LinkedHashMap<>();
        try {
            for (int i = 0; i < group.members().size(); i++) {
                FileMeta member = group.members().get(i);
                String digest = futures.get(i).get();
                fileRepository.updateContentHash(member.id(), digest);
                byDigest.computeIfAbsent(digest, k -> new ArrayList<>()).add(member);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cancelAll(futures);
            throw new FileArkException(ErrorCode.SCAN_CANCELLED, "哈希任务被中断", e.getMessage(), e);
        } catch (Exception e) {
            cancelAll(futures);
            if (e.getCause() instanceof FileArkException fae) {
                throw fae;
            }
            throw new FileArkException(ErrorCode.IO_ERROR, "哈希任务失败", e.getMessage(), e);
        }
        return byDigest.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(e -> new DuplicateDetector.ConfirmedGroup(e.getKey(), e.getValue()))
                .toList();
    }

    private static void cancelAll(List<Future<String>> futures) {
        for (Future<String> f : futures) {
            f.cancel(true);
        }
    }

    private static List<Long> ids(List<FileMeta> members) {
        return members.stream().map(FileMeta::id).toList();
    }

    private static String stats(long files, long groups, long reclaimable, long reusedHashes) {
        try {
            return JSON.writeValueAsString(Map.of(
                    "files", files, "confirmedGroups", groups,
                    "reclaimableBytes", reclaimable, "reusedHashes", reusedHashes));
        } catch (IOException e) {
            return null;
        }
    }

    private static String errorStats(Exception e) {
        try {
            Map<String, Object> m = new HashMap<>();
            m.put("error", String.valueOf(e.getMessage()));
            return JSON.writeValueAsString(m);
        } catch (IOException ignored) {
            return null;
        }
    }
}
