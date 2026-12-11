package com.fileark.core.execute;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fileark.core.plan.Operation;
import com.fileark.core.plan.OperationStatus;
import com.fileark.core.plan.PlanStatus;
import com.fileark.core.port.PlanStore;
import com.fileark.core.port.ScanStore;
import com.fileark.core.port.UndoLogStore;
import com.fileark.core.scan.ScanStatus;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 启动崩溃恢复：重放中断的 EXECUTING 计划并收敛残留扫描 */
public final class RecoveryService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final PlanStore planStore;
    private final UndoLogStore undoLogStore;
    private final FileOps fileOps;
    private final TransactionalExecutor executor;
    private final ScanStore scanStore;

    public RecoveryService(PlanStore planStore, UndoLogStore undoLogStore,
                           FileOps fileOps, TransactionalExecutor executor, ScanStore scanStore) {
        this.planStore = planStore;
        this.undoLogStore = undoLogStore;
        this.fileOps = fileOps;
        this.executor = executor;
        this.scanStore = scanStore;
    }

    /** 恢复所有残留的 EXECUTING 计划 */
    public int recoverOnStartup() {
        int count = 0;
        Set<Long> visited = new HashSet<>();
        while (true) {
            Optional<PlanStore.PlanRow> opt = planStore.findExecutingPlan();
            if (opt.isEmpty() || !visited.add(opt.get().id())) {
                break;
            }
            count += recover(opt.get());
        }
        return count;
    }

    /** 将中断进程遗留的 RUNNING 扫描标记为 FAILED */
    public int recoverStaleScans() {
        int fixed = 0;
        for (ScanStore.ScanRow row : scanStore.list()) {
            if (row.status() == ScanStatus.RUNNING) {
                try {
                    scanStore.updateStatus(row.id(), ScanStatus.FAILED,
                            JSON.writeValueAsString(Map.of("error", "进程中断：上次运行未完成")));
                } catch (IOException ignored) {
                    scanStore.updateStatus(row.id(), ScanStatus.FAILED, null);
                }
                fixed++;
            }
        }
        return fixed;
    }

    private int recover(PlanStore.PlanRow row) {
        List<Operation> ops = planStore.operationsOf(row.id());
        Deque<Operation> rollbackable = new ArrayDeque<>();
        boolean contradiction = false;
        for (Operation op : ops) {
            switch (op.status()) {
                case DONE -> {
                    if (hasUndoAndConsistent(row.id(), op)) {
                        rollbackable.push(op);
                    } else {
                        contradiction = true;
                    }
                }
                case PENDING -> {
                    if (handlePendingWithWal(row.id(), op, rollbackable)) {
                        contradiction = true;
                    }
                }
                default -> {
                }
            }
        }
        try {
            if (!rollbackable.isEmpty()) {
                planStore.updatePlanStatus(row.id(), PlanStatus.EXECUTED, null);
                executor.rollback(row.id());
                if (contradiction) {
                    planStore.updatePlanStatus(row.id(), PlanStatus.NEEDS_REVIEW,
                            "已回滚可核对的条目；存在无法核对的条目，需人工复核");
                }
            } else {
                planStore.updatePlanStatus(row.id(),
                        contradiction ? PlanStatus.NEEDS_REVIEW : PlanStatus.ROLLED_BACK,
                        contradiction ? "存在无法核对的条目，需人工复核" : null);
            }
        } catch (Exception e) {
            planStore.updatePlanStatus(row.id(), PlanStatus.NEEDS_REVIEW,
                    "自动恢复未完成: " + e.getMessage());
        }
        return 1;
    }

    /** 检查 PENDING 操作是否已落盘 WAL：若目标文件已移动则纳入回滚，否则按未执行清理 */
    private boolean handlePendingWithWal(long planId, Operation op, Deque<Operation> rollbackable) {
        List<UndoRecord> records = undoLogStore.forOperation(planId, op.id());
        if (records.isEmpty()) {
            planStore.updateOperationStatus(planId, op.id(), OperationStatus.SKIPPED, "崩溃时未执行");
            return false;
        }
        UndoRecord rec = records.getFirst();
        try {
            UndoPayload p = JSON.readValue(rec.payloadJson(), UndoPayload.class);
            Path target = rec.kind() == UndoKind.RESTORE_FROM_QUARANTINE
                    ? Path.of(p.quarantinePath()) : Path.of(p.dst());
            Path src = Path.of(p.src());
            if (fileOps.exists(target)) {
                planStore.updateOperationStatus(planId, op.id(), OperationStatus.DONE, null);
                rollbackable.push(op);
                return false;
            }
            if (fileOps.exists(src)) {
                if (p.createdDirs() != null) {
                    List<String> dirs = new ArrayList<>(p.createdDirs());
                    dirs.sort((a, b) -> Integer.compare(b.length(), a.length()));
                    for (String d : dirs) {
                        if (!fileOps.deleteDirIfEmpty(Path.of(d))) {
                            break;
                        }
                    }
                }
                undoLogStore.markApplied(planId, op.id());
                planStore.updateOperationStatus(planId, op.id(), OperationStatus.SKIPPED, "崩溃时未执行");
                return false;
            }
            return true;
        } catch (IOException e) {
            return true;
        }
    }

    private boolean hasUndoAndConsistent(long planId, Operation op) {
        List<UndoRecord> records = undoLogStore.forOperation(planId, op.id());
        if (records.isEmpty()) {
            return false;
        }
        try {
            UndoPayload p = JSON.readValue(records.getFirst().payloadJson(), UndoPayload.class);
            return switch (records.getFirst().kind()) {
                case MOVE_BACK, RENAME_BACK ->
                        fileOps.exists(Path.of(p.dst())) || fileOps.exists(Path.of(p.src()));
                case RESTORE_FROM_QUARANTINE ->
                        fileOps.exists(Path.of(p.quarantinePath())) || fileOps.exists(Path.of(p.src()));
            };
        } catch (IOException e) {
            return false;
        }
    }
}
