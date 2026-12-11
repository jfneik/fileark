package com.fileark.core.model;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileMetaTest {

    @Test
    void readsRegularFileMetadata(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sample.json");
        byte[] bytes = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
        Files.write(file, bytes);

        FileMeta meta = FileMeta.of(file);
        assertThat(meta.id()).isZero();
        assertThat(meta.path()).isEqualTo(file);
        assertThat(meta.size()).isEqualTo(bytes.length);
        assertThat(meta.mtime()).isNotNull();
        assertThat(meta.category()).isEqualTo(Category.CODE);
    }

    @Test
    void rejectsDirectoryWithInvalidPath(@TempDir Path dir) {
        assertThatThrownBy(() -> FileMeta.of(dir))
                .isInstanceOf(FileArkException.class)
                .extracting(e -> ((FileArkException) e).code())
                .isEqualTo(ErrorCode.INVALID_PATH);
    }

    @Test
    void wrapsMissingFileAsIoErrorWithCause(@TempDir Path dir) {
        Path missing = dir.resolve("nope.txt");
        assertThatThrownBy(() -> FileMeta.of(missing))
                .isInstanceOf(FileArkException.class)
                .satisfies(e -> {
                    FileArkException ex = (FileArkException) e;
                    assertThat(ex.code()).isEqualTo(ErrorCode.IO_ERROR);
                    assertThat(ex.getCause()).isNotNull();
                });
    }

    @Test
    void validatesInvariantsInConstructor(@TempDir Path dir) {
        Path p = dir.resolve("a");
        Instant now = Instant.now();
        assertThatThrownBy(() -> new FileMeta(-1, p, 0, now, null, Category.OTHER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FileMeta(0, p, -1, now, null, Category.OTHER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FileMeta(0, null, 0, now, null, Category.OTHER))
                .isInstanceOf(NullPointerException.class);
    }
}
