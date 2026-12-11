package com.fileark.core.plan;

import com.fileark.core.dedup.DuplicateDetector;
import com.fileark.core.dedup.KeepStrategy;
import com.fileark.core.model.FileMeta;
import com.fileark.core.rule.PathTemplate;
import com.fileark.core.rule.Rule;
import com.fileark.core.rule.RuleAction;
import com.fileark.core.rule.RuleEngine;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** 计划构建器（dry-run 与实际执行共用同一构建逻辑） */
public final class Planner {

    private final RuleEngine ruleEngine;
    private final Clock clock;

    public Planner(RuleEngine ruleEngine, Clock clock) {
        this.ruleEngine = ruleEngine;
        this.clock = clock;
    }

    /** 重复组清理计划：保留选中项，其余移入安全区 */
    public Plan fromDuplicateGroup(DuplicateDetector.ConfirmedGroup group, KeepStrategy strategy,
                                   String description) {
        List<FileMeta> members = group.members();
        FileMeta keep = strategy.pick(members);
        List<Operation> ops = members.stream()
                .filter(f -> (f.id() != 0 && keep.id() != 0)
                        ? f.id() != keep.id()
                        : !f.path().equals(keep.path()))
                .sorted(Comparator.comparing(f -> f.path().toString()))
                .map(f -> Operation.pending(OperationType.DELETE_TO_QUARANTINE, f.path(), null,
                        f.size(), f.mtime()))
                .toList();
        return new Plan(0, PlanStatus.PLANNED, description, null, ops);
    }

    /** 规则整理计划 */
    public Plan fromRules(List<FileMeta> files, List<Rule> rules, Path baseDir, String description) {
        List<Operation> ops = new ArrayList<>();
        for (FileMeta f : files) {
            Optional<RuleAction> match = ruleEngine.firstMatch(f, rules);
            if (match.isEmpty()) {
                continue;
            }
            RuleAction action = match.get();
            Operation op = switch (action.type()) {
                case MOVE -> {
                    Path dstDir = PathTemplate.renderDir(action.targetTemplate(), baseDir, f, clock);
                    yield Operation.pending(OperationType.MOVE, f.path(),
                            dstDir.resolve(f.path().getFileName()), f.size(), f.mtime());
                }
                case RENAME -> {
                    String newName = PathTemplate.renderName(action.targetTemplate(), f, clock);
                    yield Operation.pending(OperationType.RENAME, f.path(),
                            f.path().resolveSibling(newName), f.size(), f.mtime());
                }
                case TAG -> null;
            };
            if (op != null && (op.dst() == null
                    || !op.dst().toAbsolutePath().normalize().equals(op.src().toAbsolutePath().normalize()))) {
                ops.add(op);
            }
        }
        return new Plan(0, PlanStatus.PLANNED, description, null, ops);
    }
}
