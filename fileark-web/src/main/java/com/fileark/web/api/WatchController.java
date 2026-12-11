package com.fileark.web.api;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.web.config.AppProperties;
import com.fileark.web.service.WatchManager;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/watch")
public class WatchController {

    private final WatchManager manager;

    public WatchController(WatchManager manager) {
        this.manager = manager;
    }

    public record StartWatchRequest(String dir) {
    }

    public record WatchStatus(String dir, boolean active) {
    }

    @GetMapping
    public Map<String, Object> status() {
        List<String> activeDirs = manager.list();
        return Map.of(
                "active", activeDirs.stream().map(d -> new WatchStatus(d, true)).toList(),
                "rulesEnabled", manager.hasEnabledRules());
    }

    @PostMapping
    public Map<String, Object> start(@RequestBody StartWatchRequest request) {
        if (request == null || request.dir() == null || request.dir().isBlank()) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "监控目录不能为空");
        }
        Path dir = AppProperties.expand(request.dir()).toAbsolutePath().normalize();
        if (dir.getParent() == null || ScanController.isUserHome(dir)) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "不能监控磁盘根目录或整个用户主目录");
        }
        try {
            manager.start(dir);
        } catch (Exception e) {
            throw new FileArkException(ErrorCode.INVALID_PATH,
                    "无法启动监控: " + dir, e.getMessage(), e);
        }
        return Map.of("dir", dir.toString(), "watching", true);
    }

    @DeleteMapping
    public Map<String, Object> stop(@RequestParam String dir) {
        if (dir == null || dir.isBlank()) {
            throw new FileArkException(ErrorCode.INVALID_PATH, "监控目录不能为空");
        }
        Path normalized = AppProperties.expand(dir).toAbsolutePath().normalize();
        manager.stop(normalized);
        return Map.of("dir", normalized.toString(), "watching", false);
    }
}
