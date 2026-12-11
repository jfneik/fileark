package com.fileark.core.watch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** 目录实时监控：WatchService 递归监听、防抖与稳定性检查 */
public final class DirectoryWatcher implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DirectoryWatcher.class);
    private static final int MAX_STABILITY_RETRIES = 10;

    private final Path dir;
    private final long debounceMillis;
    private final Consumer<Path> onNewFile;
    private final FileStabilityChecker stability;
    private final WatchService watchService;
    private final Set<Path> registered = new HashSet<>();
    private final Map<Path, Long> lastEventAt = new HashMap<>();
    private final Map<Path, Integer> retryCounts = new HashMap<>();
    private Thread worker;
    private volatile boolean running;

    public DirectoryWatcher(Path dir, long debounceMillis,
                            Consumer<Path> onNewFile, FileStabilityChecker stability) throws IOException {
        this.dir = dir;
        this.debounceMillis = debounceMillis;
        this.onNewFile = onNewFile;
        this.stability = stability;
        this.watchService = dir.getFileSystem().newWatchService();
    }

    public Path dir() {
        return dir;
    }

    /** 递归注册目录并启动后台监控线程 */
    public void start() throws IOException {
        try {
            registerRecursive(dir, false);
        } catch (IOException | RuntimeException e) {
            closeQuietly();
            throw e;
        }
        running = true;
        worker = new Thread(this::loop, "fileark-watch-" + dir.getFileName());
        worker.setDaemon(true);
        worker.start();
    }

    private void registerRecursive(Path root, boolean sweepExisting) throws IOException {
        Path normalized = root.toAbsolutePath().normalize();
        if (registered.contains(normalized)) {
            return;
        }
        registered.add(normalized);
        normalized.register(watchService, StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_MODIFY);
        try (var stream = Files.list(normalized)) {
            for (Iterator<Path> it = stream.iterator(); it.hasNext(); ) {
                Path child = it.next();
                if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        registerRecursive(child, sweepExisting);
                    } catch (IOException e) {
                        log.debug("跳过不可访问子目录: {}", child, e);
                    }
                } else if (sweepExisting && Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)) {
                    lastEventAt.put(child, 0L);
                }
            }
        }
    }

    private void loop() {
        try {
            while (running) {
                WatchKey key = watchService.poll(100, TimeUnit.MILLISECONDS);
                if (key != null) {
                    drain(key);
                }
                fireAgedEvents();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ClosedWatchServiceException ignored) {
            // 正常关闭时退出循环
        } finally {
            closeQuietly();
        }
    }

    @SuppressWarnings("unchecked")
    private void drain(WatchKey key) {
        Path watched = (Path) key.watchable();
        for (WatchEvent<?> event : key.pollEvents()) {
            if (event.kind() == StandardWatchEventKinds.OVERFLOW) {
                continue;
            }
            Path child = watched.resolve(((WatchEvent<Path>) event).context());
            try {
                if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)
                        && event.kind() == StandardWatchEventKinds.ENTRY_CREATE) {
                    registerRecursive(child, true);
                } else if (Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)) {
                    lastEventAt.put(child, System.currentTimeMillis());
                    retryCounts.remove(child);
                }
            } catch (IOException e) {
                log.debug("子目录注册失败，跳过: {}", child, e);
            }
        }
        if (!key.reset()) {
            registered.remove(watched);
        }
    }

    private void fireAgedEvents() {
        long now = System.currentTimeMillis();
        lastEventAt.entrySet().removeIf(entry -> {
            if (now - entry.getValue() < debounceMillis) {
                return false;
            }
            Path file = entry.getKey();
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                retryCounts.remove(file);
                return true;
            }
            if (stability.isStable(file)) {
                retryCounts.remove(file);
                try {
                    onNewFile.accept(file);
                } catch (RuntimeException e) {
                    log.warn("单个文件自动整理失败: {}", file, e);
                }
                return true;
            }
            int retries = retryCounts.merge(file, 1, Integer::sum);
            if (retries < MAX_STABILITY_RETRIES) {
                entry.setValue(now);
                return false;
            }
            retryCounts.remove(file);
            return true;
        });
    }

    private void closeQuietly() {
        try {
            watchService.close();
        } catch (IOException e) {
            log.debug("关闭 WatchService 失败", e);
        }
    }

    @Override
    public void close() {
        running = false;
        if (worker != null) {
            worker.interrupt();
        }
        closeQuietly();
    }
}
