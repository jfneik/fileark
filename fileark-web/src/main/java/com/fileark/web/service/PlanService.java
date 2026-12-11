package com.fileark.web.service;

import com.fileark.core.dedup.DuplicateDetector;
import com.fileark.core.dedup.KeepStrategy;
import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.model.FileMeta;
import com.fileark.core.plan.Operation;
import com.fileark.core.plan.Plan;
import com.fileark.core.plan.PlanStatus;
import com.fileark.core.plan.Planner;
import com.fileark.core.port.DuplicateStore;
import com.fileark.core.port.FileRepository;
import com.fileark.core.port.RuleStore;
import com.fileark.core.port.ScanStore;
import com.fileark.core.rule.Rule;
import com.fileark.core.scan.ScanStatus;
import com.fileark.web.api.CreatePlanRequest;
import com.fileark.web.config.AppProperties;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 计划草稿构建服务 */
@Service
public class PlanService {

    private final Planner planner;
    private final DuplicateStore duplicateStore;
    private final RuleStore ruleStore;
    private final ScanStore scanStore;
    private final FileRepository fileRepository;

    public PlanService(Planner planner, DuplicateStore duplicateStore,
                       RuleStore ruleStore, ScanStore scanStore, FileRepository fileRepository) {
        this.planner = planner;
        this.duplicateStore = duplicateStore;
        this.ruleStore = ruleStore;
        this.scanStore = scanStore;
        this.fileRepository = fileRepository;
    }

    /** 构建计划草稿（只读，不落库） */
    public Plan buildDraft(CreatePlanRequest request) {
        if (request.refId() == null) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "缺少 refId");
        }
        return switch (request.kind()) {
            case "DUPLICATE_CLEANUP" -> {
                DuplicateStore.GroupView group = duplicateStore.findGroup(request.refId())
                        .orElseThrow(() -> new FileArkException(ErrorCode.INVALID_REQUEST,
                                "重复组不存在: " + request.refId()));
                if (group.status() != DuplicateStore.GroupStatus.CONFIRMED) {
                    throw new FileArkException(ErrorCode.INVALID_REQUEST,
                            "仅已确认的重复组可生成清理计划，当前状态: " + group.status());
                }
                if (group.members().size() < 2) {
                    throw new FileArkException(ErrorCode.INVALID_REQUEST, "重复组成员不足，无需清理");
                }
                KeepStrategy strategy = request.keepStrategyOr(KeepStrategy.NEWEST);
                yield planner.fromDuplicateGroup(new DuplicateDetector.ConfirmedGroup(
                                group.hash(), group.members()),
                        strategy, "清理重复组 #" + request.refId() + "（保留 " + strategy + "）");
            }
            case "DUPLICATE_CLEANUP_ALL" -> {
                List<DuplicateStore.GroupView> groups = duplicateStore.groupsOf(request.refId()).stream()
                        .filter(g -> g.status() == DuplicateStore.GroupStatus.CONFIRMED && g.members().size() >= 2)
                        .toList();
                if (groups.isEmpty()) {
                    throw new FileArkException(ErrorCode.INVALID_REQUEST,
                            "扫描 #" + request.refId() + " 没有可清理的确认重复组");
                }
                KeepStrategy strategy = request.keepStrategyOr(KeepStrategy.NEWEST);
                List<Operation> ops = new ArrayList<>();
                for (DuplicateStore.GroupView g : groups) {
                    ops.addAll(planner.fromDuplicateGroup(
                            new DuplicateDetector.ConfirmedGroup(g.hash(), g.members()),
                            strategy, "group#" + g.id()).operations());
                }
                yield new Plan(0, PlanStatus.PLANNED,
                        "一键清理扫描 #" + request.refId() + " 的 " + groups.size()
                                + " 个重复组（保留 " + strategy + "）", null, ops);
            }
            case "RULE_APPLY" -> {
                if (request.targetDir() == null || request.targetDir().isBlank()) {
                    throw new FileArkException(ErrorCode.INVALID_REQUEST, "RULE_APPLY 需要 targetDir");
                }
                Rule rule = ruleStore.all().stream()
                        .filter(r -> r.id() == request.refId())
                        .findFirst()
                        .orElseThrow(() -> new FileArkException(ErrorCode.INVALID_REQUEST,
                                "规则不存在: " + request.refId()));
                Path targetDir = AppProperties.expand(request.targetDir()).toAbsolutePath().normalize();
                List<FileMeta> files = findFilesUnder(targetDir);
                if (files.isEmpty()) {
                    throw new FileArkException(ErrorCode.INVALID_REQUEST,
                            "目标目录 " + targetDir + " 在已完成的扫描索引中没有文件，请先扫描该目录");
                }
                yield planner.fromRules(files, List.of(rule), targetDir,
                        "应用规则「" + rule.name() + "」于 " + targetDir);
            }
            default -> throw new FileArkException(ErrorCode.INVALID_REQUEST, "未知计划类型: " + request.kind());
        };
    }

    private List<FileMeta> findFilesUnder(Path targetDir) {
        List<ScanStore.ScanRow> doneScans = scanStore.list().stream()
                .filter(r -> r.status() == ScanStatus.DONE)
                .sorted(Comparator.comparingLong(ScanStore.ScanRow::id).reversed())
                .toList();
        if (doneScans.isEmpty()) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "尚无已完成的扫描，请先扫描目标目录");
        }
        for (ScanStore.ScanRow scan : doneScans) {
            List<FileMeta> matched = fileRepository.byScan(scan.id()).stream()
                    .filter(f -> f.path().toAbsolutePath().normalize().startsWith(targetDir))
                    .toList();
            if (!matched.isEmpty()) {
                return matched;
            }
        }
        return List.of();
    }
}
