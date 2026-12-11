package com.fileark.web.api;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.model.FileMeta;
import com.fileark.core.orchestrator.ScanOrchestrator;
import com.fileark.core.port.DuplicateStore;
import com.fileark.core.port.ScanStore;
import com.fileark.core.scan.ScanStatus;
import com.fileark.web.config.AppProperties;
import com.fileark.web.service.ScanRunner;
import com.fileark.web.sse.SseHub;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/scans")
public class ScanController {

    private final ScanOrchestrator orchestrator;
    private final ScanStore scanStore;
    private final DuplicateStore duplicateStore;
    private final ScanRunner scanRunner;
    private final SseHub sseHub;

    public ScanController(ScanOrchestrator orchestrator, ScanStore scanStore,
                          DuplicateStore duplicateStore, ScanRunner scanRunner, SseHub sseHub) {
        this.orchestrator = orchestrator;
        this.scanStore = scanStore;
        this.duplicateStore = duplicateStore;
        this.scanRunner = scanRunner;
        this.sseHub = sseHub;
    }

    public record CreateScanRequest(String rootPath) {
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody CreateScanRequest request) {
        if (request == null || request.rootPath() == null || request.rootPath().isBlank()) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "扫描目录不能为空");
        }
        Path root = AppProperties.expand(request.rootPath()).toAbsolutePath().normalize();
        if (root.getParent() == null) {
            throw new FileArkException(ErrorCode.INVALID_PATH,
                    "不能扫描磁盘根目录，请选择具体的工作目录");
        }
        if (isUserHome(root)) {
            throw new FileArkException(ErrorCode.INVALID_PATH,
                    "不要扫描整个用户主目录，请选择其中的子目录，如 ~/Downloads");
        }
        if (!Files.isDirectory(root)) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "根目录不存在或不是目录: " + root);
        }
        long scanId = orchestrator.createScan(root);
        scanRunner.submit(scanId, root);
        return Map.of("scanId", scanId, "status", "RUNNING");
    }

    @GetMapping
    public List<ScanStore.ScanRow> list() {
        return scanStore.list();
    }

    @GetMapping("/{id}")
    public ResponseEntity<ScanStore.ScanRow> get(@PathVariable long id) {
        return ResponseEntity.of(scanStore.find(id));
    }

    @PostMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable long id) {
        scanRunner.cancel(id);
        return Map.of("scanId", id, "cancelling", true);
    }

    @GetMapping("/{id}/duplicates")
    public List<GroupDto> duplicates(@PathVariable long id,
                                     @RequestParam(required = false) String status) {
        return duplicateStore.groupsOf(id).stream()
                .filter(g -> status == null || g.status().name().equalsIgnoreCase(status))
                .map(GroupDto::of)
                .toList();
    }

    /** 导出重复报告 CSV */
    @GetMapping("/{id}/duplicates/export")
    public ResponseEntity<byte[]> exportDuplicates(@PathVariable long id) {
        scanStore.find(id).orElseThrow(() ->
                new FileArkException(ErrorCode.INVALID_REQUEST, "扫描不存在: " + id));
        StringBuilder csv = new StringBuilder("group_id,hash,status,path,size_bytes,mtime\n");
        for (DuplicateStore.GroupView g : duplicateStore.groupsOf(id)) {
            for (FileMeta m : g.members()) {
                csv.append(g.id()).append(',')
                        .append(csvEscape(g.hash())).append(',')
                        .append(g.status()).append(',')
                        .append(csvEscape(m.path().toString())).append(',')
                        .append(m.size()).append(',')
                        .append(csvEscape(m.mtime() == null ? "" : m.mtime().toString()))
                        .append('\n');
            }
        }
        byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=scan-" + id + "-duplicates.csv")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }

    private static String csvEscape(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable long id) {
        ScanStore.ScanRow row = scanStore.find(id).orElseThrow(() ->
                new FileArkException(ErrorCode.INVALID_REQUEST, "扫描不存在: " + id));
        if (row.status() != ScanStatus.RUNNING) {
            SseEmitter doneEmitter = new SseEmitter(0L);
            try {
                doneEmitter.send(SseEmitter.event().name("phase").data(row.status().name()));
            } catch (IOException ignored) {
            }
            doneEmitter.complete();
            return doneEmitter;
        }
        SseEmitter emitter = sseHub.subscribe(id);
        try {
            emitter.send(SseEmitter.event().name("phase").data("SCANNING"));
        } catch (IOException e) {
            emitter.complete();
        }
        return emitter;
    }

    static boolean isUserHome(Path path) {
        String homeProp = System.getProperty("user.home");
        if (homeProp == null || homeProp.isBlank()) {
            return false;
        }
        Path home = Path.of(homeProp).toAbsolutePath().normalize();
        if (path.equals(home)) {
            return true;
        }
        try {
            return Files.exists(path) && Files.exists(home) && Files.isSameFile(path, home);
        } catch (IOException e) {
            return path.toString().equalsIgnoreCase(home.toString());
        }
    }
}
