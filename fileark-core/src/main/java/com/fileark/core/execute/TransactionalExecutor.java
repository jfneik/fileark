package com.fileark.core.execute;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.plan.Operation;
import com.fileark.core.plan.OperationStatus;
import com.fileark.core.plan.OperationType;
import com.fileark.core.plan.Plan;
import com.fileark.core.plan.PlanStatus;
import com.fileark.core.port.PlanStore;
import com.fileark.core.port.QuarantineStore;
import com.fileark.core.port.UndoLogStore;
import com.fileark.core.quarantine.QuarantineItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 事务式文件操作执行器（预检 + WAL 撤销日志 + 逆序回滚） */
public final class TransactionalExecutor {

    private static final Logger log = LoggerFactory.getLogger(TransactionalExecutor.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int LOCK_STRIPES = 64;

    private final PlanStore planStore;
    private final UndoLogStore undoLogStore;
    private final QuarantineStore quarantineStore;
    private final FileOps fileOps;
    private final PreflightChecker preflight;
    private final Path quarantineDir;
    private final Clock clock;
    private final long retentionDays;
    private final Object[] planLockStripes = new Object[LOCK_STRIPES];

    public TransactionalExecutor(PlanStore planStore,
                                 UndoLogStore undoLogStore,
                                 QuarantineStore quarantineStore,
                                 FileOps fileOps,
                                 PreflightChecker preflight,
                                 Path quarantineDir,
                                 Clock clock,
                                 long retentionDays) {
        this.planStore = planStore;
        this.undoLogStore = undoLogStore;
        this.quarantineStore = quarantineStore;
        this.fileOps = fileOps;
        this.preflight = preflight;
        this.quarantineDir = quarantineDir;
        this.clock = clock;
        this.retentionDays = retentionDays;
        for (int i = 0; i < LOCK_STRIPES; i++) {
            planLockStripes[i] = new Object();
        }
    }

    public Plan execute(long planId) {
        Plan plan = loadPlan(planId);
        if (plan.status() != PlanStatus.PLANNED) {
            throw new FileArkException(ErrorCode.PLAN_NOT_EXECUTABLE,
                    "计划不可执行，当前状态: " + plan.status());
        }
        // CAS 抢占 PLANNED -> EXECUTING
        if (!planStore.tryUpdatePlanStatus(planId, PlanStatus.PLANNED, PlanStatus.EXECUTING, null)) {
            throw new FileArkException(ErrorCode.PLAN_NOT_EXECUTABLE, "计划正在执行中，请勿重复提交");
        }
        List<Operation> ops = planStore.operationsOf(planId);
        Map<Long, PreflightIssue> issues = preflight.check(ops);
        for (Operation op : ops) {
            PreflightIssue issue = issues.get(op.id());
            if (issue != null) {
                planStore.updateOperationStatus(planId, op.id(), OperationStatus.SKIPPED,
                        issue.code() + ": " + issue.message());
            }
        }
        List<Operation> executable = ops.stream().filter(o -> !issues.containsKey(o.id())).toList();
        if (executable.isEmpty()) {
            planStore.updatePlanStatus(planId, PlanStatus.FAILED, "所有操作未通过预检");
            throw new FileArkException(ErrorCode.PLAN_NOT_EXECUTABLE, "所有操作未通过预检，计划已标记 FAILED");
        }

        Deque<Operation> done = new ArrayDeque<>();
        Operation currentOp = null;
        try {
            for (Operation op : executable) {
                currentOp = op;
                Path quarantineTarget = op.type() == OperationType.DELETE_TO_QUARANTINE
                        ? quarantineTarget(op.src()) : null;
                writeUndoBeforeMutation(planId, op, quarantineTarget);
                perform(op, quarantineTarget);
                planStore.updateOperationStatus(planId, op.id(), OperationStatus.DONE, null);
                done.push(op);
                currentOp = null;
            }
            planStore.updatePlanStatus(planId, PlanStatus.EXECUTED, null);
        } catch (Exception e) {
            if (currentOp != null) {
                planStore.updateOperationStatus(planId, currentOp.id(), OperationStatus.FAILED, e.getMessage());
            }
            try {
                if (currentOp != null) {
                    cleanupFailedOp(planId, currentOp);
                }
                rollbackDone(planId, done);
            } catch (Exception rollbackError) {
                planStore.updatePlanStatus(planId, PlanStatus.NEEDS_REVIEW,
                        "执行失败且回滚未完成，需人工复核: " + rollbackError.getMessage());
                throw new FileArkException(ErrorCode.ROLLBACK_FAILED,
                        "执行失败且自动回滚未完成，已转入人工复核", "planId=" + planId, rollbackError);
            }
            planStore.updatePlanStatus(planId, PlanStatus.FAILED, e.getMessage());
            throw new FileArkException(ErrorCode.EXECUTION_FAILED,
                    "执行失败并已自动回滚: " + e.getMessage(), "planId=" + planId, e);
        }
        return loadPlan(planId);
    }

    /** 撤销已执行的计划（逆序回滚） */
    public Plan rollback(long planId) {
        synchronized (planLockStripes[Math.floorMod(planId, LOCK_STRIPES)]) {
            return doRollback(planId);
        }
    }

    private Plan doRollback(long planId) {
        Plan plan = loadPlan(planId);
        if (plan.status() != PlanStatus.EXECUTED) {
            throw new FileArkException(ErrorCode.PLAN_NOT_EXECUTABLE,
                    "仅 EXECUTED 状态可撤销，当前状态: " + plan.status());
        }
        Deque<Operation> done = new ArrayDeque<>();
        for (Operation op : planStore.operationsOf(planId)) {
            if (op.status() == OperationStatus.DONE) {
                done.push(op);
            }
        }
        try {
            rollbackDone(planId, done);
        } catch (FileArkException e) {
            planStore.updatePlanStatus(planId, PlanStatus.NEEDS_REVIEW,
                    "撤销未完全成功，需人工复核: " + e.detail());
            throw e;
        }
        planStore.updatePlanStatus(planId, PlanStatus.ROLLED_BACK, null);
        return loadPlan(planId);
    }

    private Plan loadPlan(long planId) {
        PlanStore.PlanRow row = planStore.findPlan(planId)
                .orElseThrow(() -> new FileArkException(ErrorCode.INVALID_REQUEST, "计划不存在: " + planId));
        return new Plan(row.id(), row.status(), row.description(), row.error(),
                planStore.operationsOf(planId));
    }

    private void rollbackDone(long planId, Deque<Operation> done) {
        List<String> failures = new ArrayList<>();
        while (!done.isEmpty()) {
            Operation op = done.pop();
            List<UndoRecord> records = undoLogStore.forOperation(planId, op.id());
            if (records.isEmpty()) {
                failures.add("缺少撤销日志 op=" + op.id());
                continue;
            }
            UndoRecord record = records.getFirst();
            try {
                applyUndo(record);
                undoLogStore.markApplied(planId, op.id());
            } catch (Exception e) {
                failures.add("op=" + op.id() + " 回滚失败: " + e.getMessage());
            }
        }
        if (!failures.isEmpty()) {
            throw new FileArkException(ErrorCode.ROLLBACK_FAILED, "回滚存在失败项，需人工复核",
                    String.join("; ", failures));
        }
    }

    private void cleanupFailedOp(long planId, Operation failed) throws IOException {
        List<UndoRecord> records = undoLogStore.forOperation(planId, failed.id());
        if (records.isEmpty()) {
            return;
        }
        UndoRecord record = records.getFirst();
        UndoPayload p = fromJson(record.payloadJson());
        boolean mutated = switch (record.kind()) {
            case MOVE_BACK, RENAME_BACK -> fileOps.exists(Path.of(p.dst()));
            case RESTORE_FROM_QUARANTINE -> fileOps.exists(Path.of(p.quarantinePath()));
        };
        if (mutated) {
            applyUndo(record);
            undoLogStore.markApplied(planId, failed.id());
            return;
        }
        try {
            if (p.createdDirs() != null) {
                List<String> dirs = new ArrayList<>(p.createdDirs());
                dirs.sort((a, b) -> Integer.compare(b.length(), a.length()));
                for (String d : dirs) {
                    if (!fileOps.deleteDirIfEmpty(Path.of(d))) {
                        break;
                    }
                }
            }
            undoLogStore.markApplied(planId, failed.id());
        } catch (IOException e) {
            log.warn("失败条目目录清理未完成 planId={} opId={}", planId, failed.id(), e);
        }
    }

    private void writeUndoBeforeMutation(long planId, Operation op, Path quarantineTarget) {
        UndoPayload payload = switch (op.type()) {
            case MOVE -> {
                List<Path> created = missingParents(op.dst().getParent());
                yield new UndoPayload(op.src().toString(), op.dst().toString(), null,
                        created.stream().map(Path::toString).toList());
            }
            case RENAME -> new UndoPayload(op.src().toString(), op.dst().toString(), null, List.of());
            case DELETE_TO_QUARANTINE -> new UndoPayload(op.src().toString(), null,
                    quarantineTarget.toString(), List.of());
        };
        UndoKind kind = switch (op.type()) {
            case MOVE -> UndoKind.MOVE_BACK;
            case RENAME -> UndoKind.RENAME_BACK;
            case DELETE_TO_QUARANTINE -> UndoKind.RESTORE_FROM_QUARANTINE;
        };
        undoLogStore.append(planId, op.id(), kind, toJson(payload));
    }

    private void perform(Operation op, Path quarantineTarget) throws IOException {
        switch (op.type()) {
            case MOVE -> {
                fileOps.mkdirs(op.dst().getParent());
                fileOps.move(op.src(), op.dst());
            }
            case RENAME -> fileOps.move(op.src(), op.dst());
            case DELETE_TO_QUARANTINE -> {
                fileOps.mkdirs(quarantineDir);
                fileOps.move(op.src(), quarantineTarget);
                quarantineStore.insert(new QuarantineItem(
                        0, op.src().toString(), quarantineTarget.toString(),
                        op.expectedSize(), null,
                        Instant.now(clock),
                        Instant.now(clock).plus(Duration.ofDays(retentionDays)),
                        false));
            }
        }
    }

    private void applyUndo(UndoRecord record) throws IOException {
        UndoPayload p = fromJson(record.payloadJson());
        Path src = Path.of(p.src());
        switch (record.kind()) {
            case MOVE_BACK -> {
                Path dst = Path.of(p.dst());
                if (fileOps.exists(dst)) {
                    if (src.getParent() != null) {
                        fileOps.mkdirs(src.getParent());
                    }
                    fileOps.move(dst, src);
                    cleanupCreatedDirs(p.createdDirs());
                } else if (!fileOps.exists(src)) {
                    throw new IOException("撤销时目标与源路径均不存在: " + dst);
                }
            }
            case RENAME_BACK -> {
                Path dst = Path.of(p.dst());
                if (fileOps.exists(dst)) {
                    fileOps.move(dst, src);
                } else if (!fileOps.exists(src)) {
                    throw new IOException("撤销时目标与源路径均不存在: " + dst);
                }
            }
            case RESTORE_FROM_QUARANTINE -> {
                Path qPath = Path.of(p.quarantinePath());
                if (fileOps.exists(qPath)) {
                    if (src.getParent() != null) {
                        fileOps.mkdirs(src.getParent());
                    }
                    fileOps.move(qPath, src);
                    quarantineStore.findByQuarantinePath(p.quarantinePath())
                            .ifPresent(i -> quarantineStore.delete(i.id()));
                } else if (!fileOps.exists(src)) {
                    throw new IOException("撤销时安全区文件与源路径均不存在: " + qPath);
                }
            }
        }
    }

    private void cleanupCreatedDirs(List<String> createdDirs) throws IOException {
        if (createdDirs == null || createdDirs.isEmpty()) {
            return;
        }
        List<String> dirs = new ArrayList<>(createdDirs);
        dirs.sort((a, b) -> Integer.compare(b.length(), a.length()));
        for (String d : dirs) {
            if (!fileOps.deleteDirIfEmpty(Path.of(d))) {
                break;
            }
        }
    }

    private List<Path> missingParents(Path dir) {
        List<Path> missing = new ArrayList<>();
        Path cur = dir;
        while (cur != null && !fileOps.exists(cur)) {
            missing.add(0, cur);
            cur = cur.getParent();
        }
        return missing;
    }

    private Path quarantineTarget(Path src) {
        String name = src.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 ? name.substring(dot) : "";
        return quarantineDir.resolve(UUID.randomUUID() + ext);
    }

    private static String toJson(UndoPayload p) {
        try {
            return JSON.writeValueAsString(p);
        } catch (IOException e) {
            throw new IllegalStateException("撤销载荷序列化失败", e);
        }
    }

    private static UndoPayload fromJson(String json) {
        try {
            return JSON.readValue(json, UndoPayload.class);
        } catch (IOException e) {
            throw new FileArkException(ErrorCode.IO_ERROR, "撤销载荷解析失败", json, e);
        }
    }
}
