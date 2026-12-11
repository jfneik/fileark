package com.fileark.web.api;

import com.fileark.core.model.Category;
import com.fileark.core.model.FileMeta;
import com.fileark.core.port.FileRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.time.Duration;

/** 缩略图接口（仅按已索引档案 ID 读取） */
@RestController
@RequestMapping("/api/files")
public class FileController {

    private static final int THUMB_MAX_WIDTH = 240;

    private final FileRepository fileRepository;

    public FileController(FileRepository fileRepository) {
        this.fileRepository = fileRepository;
    }

    @GetMapping("/{id}/thumbnail")
    public ResponseEntity<byte[]> thumbnail(@PathVariable long id) {
        FileMeta meta = fileRepository.findById(id)
                .filter(f -> f.category() == Category.IMAGE)
                .filter(f -> Files.isRegularFile(f.path(), LinkOption.NOFOLLOW_LINKS))
                .orElse(null);
        if (meta == null) {
            return ResponseEntity.notFound().build();
        }
        try (InputStream in = Files.newInputStream(meta.path())) {
            BufferedImage source = ImageIO.read(in);
            if (source == null) {
                return ResponseEntity.notFound().build();
            }
            int w = source.getWidth();
            int h = source.getHeight();
            double scale = Math.min(1.0, (double) THUMB_MAX_WIDTH / Math.max(1, w));
            int tw = Math.max(1, (int) Math.round(w * scale));
            int th = Math.max(1, (int) Math.round(h * scale));
            BufferedImage thumb = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = thumb.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(source, 0, 0, tw, th, null);
            } finally {
                g.dispose();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(thumb, "png", out);
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_PNG)
                    .cacheControl(CacheControl.maxAge(Duration.ofHours(1)))
                    .body(out.toByteArray());
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }
}
