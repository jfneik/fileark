package com.fileark.web.service;

import com.fileark.core.execute.TransactionalExecutor;
import com.fileark.core.model.FileMeta;
import com.fileark.core.plan.Operation;
import com.fileark.core.plan.Plan;
import com.fileark.core.plan.PlanStatus;
import com.fileark.core.plan.Planner;
import com.fileark.core.port.PlanStore;
import com.fileark.core.port.RuleStore;
import com.fileark.core.port.SettingsStore;
import com.fileark.core.rule.Rule;
import com.fileark.core.rule.RuleEngine;
import com.fileark.core.watch.DirectoryWatcher;
import com.fileark.core.watch.FileStabilityChecker;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 目录监控管理（持久化绑定于 SettingsStore: watch.dirs） */
@Component
public class WatchManager {

    public static final String SETTINGS_KEY = "watch.dirs";
    private static final Logger log = LoggerFactory.getLogger(WatchManager.class);

    private final RuleStore ruleStore;
    private final RuleEngine ruleEngine;
    private final Planner planner;
    private final PlanStore planStore;
    private final TransactionalExecutor executor;
    private final SettingsStore settings;
    private final Map<String, DirectoryWatcher> active = new ConcurrentHashMap<>();

    public WatchManager(RuleStore ruleStore, RuleEngine ruleEngine, Planner planner,
                        PlanStore planStore, TransactionalExecutor executor, SettingsStore settings) {
        this.ruleStore = ruleStore;
        this.ruleEngine = ruleEngine;
        this.planner = planner;
        this.planStore = planStore;
        this.executor = executor;
        this.settings = settings;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void restoreBindings() {
        String saved = settings.get(SETTINGS_KEY).orElse("");
        for (String dir : saved.split(",")) {
            if (dir.isBlank()) {
                continue;
            }
            try {
                Path normalized = Path.of(dir.trim()).toAbsolutePath().normalize();
                if (Files.isDirectory(normalized)) {
                    startInternal(normalized);
                    log.info("已恢复目录监控: {}", normalized);
                }
            } catch (Exception e) {
                log.warn("恢复目录监控失败，已跳过: {} ({})", dir, e.getMessage());
            }
        }
    }

    public synchronized void start(Path dir) throws IOException {
        Path normalized = dir.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized)) {
            throw new IllegalArgumentException("监控目录不存在或不是目录: " + normalized);
        }
        if (active.containsKey(normalized.toString())) {
            return;
        }
        startInternal(normalized);
        persist();
    }

    public synchronized void stop(Path dir) {
        Path normalized = dir.toAbsolutePath().normalize();
        DirectoryWatcher watcher = active.remove(normalized.toString());
        if (watcher != null) {
            watcher.close();
        }
        persist();
    }

    @PreDestroy
    public void shutdown() {
        active.values().forEach(DirectoryWatcher::close);
        active.clear();
    }

    public List<String> list() {
        return new ArrayList<>(active.keySet());
    }

    private void startInternal(Path watchRoot) {
        try {
            DirectoryWatcher watcher = new DirectoryWatcher(watchRoot, 500,
                    file -> handleNewFile(watchRoot, file), new FileStabilityChecker());
            watcher.start();
            active.put(watchRoot.toString(), watcher);
        } catch (IOException e) {
            throw new IllegalStateException("无法监控目录: " + watchRoot, e);
        }
    }

    /** 使用监控根目录作为基准目录，避免递归子目录重复套娃移动 */
    void handleNewFile(Path watchRoot, Path file) {
        try {
            FileMeta meta = FileMeta.of(file);
            List<Rule> rules = ruleStore.all();
            if (ruleEngine.firstMatch(meta, rules).isEmpty()) {
                return;
            }
            List<Operation> ops = planOps(meta, rules, watchRoot);
            if (ops.isEmpty()) {
                return;
            }
            long planId = planStore.create(PlanStatus.PLANNED,
                    "自动整理（监控）: " + file.getFileName(), ops);
            PlanStatus result = executor.execute(planId).status();
            log.info("监控自动整理完成: {} -> 计划 #{} {}", file, planId, result);
        } catch (Exception e) {
            log.warn("监控自动整理失败: {} ({})", file, e.getMessage());
        }
    }

    private List<Operation> planOps(FileMeta meta, List<Rule> rules, Path baseDir) {
        Plan draft = planner.fromRules(List.of(meta), rules, baseDir, "auto");
        return draft.operations();
    }

    private void persist() {
        settings.put(SETTINGS_KEY, String.join(",", active.keySet()));
    }

    public boolean hasEnabledRules() {
        return ruleStore.all().stream().anyMatch(Rule::enabled);
    }
}
