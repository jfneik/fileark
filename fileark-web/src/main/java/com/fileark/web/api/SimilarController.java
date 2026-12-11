package com.fileark.web.api;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.model.Category;
import com.fileark.core.model.FileMeta;
import com.fileark.core.port.FileRepository;
import com.fileark.core.port.ScanStore;
import com.fileark.core.similar.DHash;
import com.fileark.core.similar.SimilarImageGrouper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 相似图片 dHash 分组接口 */
@RestController
@RequestMapping("/api/scans/{id}/similar")
public class SimilarController {

    private final FileRepository fileRepository;
    private final ScanStore scanStore;
    private final SimilarImageGrouper grouper = new SimilarImageGrouper();

    public SimilarController(FileRepository fileRepository, ScanStore scanStore) {
        this.fileRepository = fileRepository;
        this.scanStore = scanStore;
    }

    @GetMapping
    public List<List<FileEntryDto>> similar(@PathVariable long id,
                                            @RequestParam(defaultValue = "10") int threshold) {
        if (threshold < 0 || threshold > 64) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "阈值须在 0 到 64 之间");
        }
        scanStore.find(id).orElseThrow(() ->
                new FileArkException(ErrorCode.INVALID_REQUEST, "扫描不存在: " + id));
        List<FileMeta> images = fileRepository.byScan(id).stream()
                .filter(f -> f.category() == Category.IMAGE)
                .filter(f -> Files.isRegularFile(f.path(), LinkOption.NOFOLLOW_LINKS))
                .toList();
        Map<FileMeta, Long> hashes = new HashMap<>();
        for (FileMeta img : images) {
            try {
                hashes.put(img, DHash.hashFile(img.path()));
            } catch (IOException | RuntimeException ignored) {
                // 跳过损坏或无法解码的图片
            }
        }
        return grouper.group(hashes, threshold).stream()
                .map(group -> group.stream().map(FileEntryDto::of).toList())
                .toList();
    }
}
