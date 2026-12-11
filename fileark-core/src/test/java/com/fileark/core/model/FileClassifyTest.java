package com.fileark.core.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileClassifyTest {

    @Test
    void detectsPlainTextFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("notes.txt");
        Files.writeString(file, "hello fileark", StandardCharsets.UTF_8);

        FileClassify.Detected detected = FileClassify.detect(file);
        assertThat(detected.mimeType()).isEqualTo("text/plain");
        assertThat(detected.category()).isEqualTo(Category.DOCUMENT);
    }

    @Test
    void detectsPngMagicBytesEvenWithoutExtension(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("mystery");
        byte[] pngHeader = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        Files.write(file, pngHeader);

        FileClassify.Detected detected = FileClassify.detect(file);
        assertThat(detected.mimeType()).isEqualTo("image/png");
        assertThat(detected.category()).isEqualTo(Category.IMAGE);
    }

    @Test
    void returnsOtherWhenFileMissing(@TempDir Path dir) {
        FileClassify.Detected detected = FileClassify.detect(dir.resolve("missing.bin"));
        assertThat(detected.mimeType()).isNull();
        assertThat(detected.category()).isEqualTo(Category.OTHER);
    }

    @Test
    void rejectsNullPath() {
        assertThatThrownBy(() -> FileClassify.detect(null))
                .isInstanceOf(NullPointerException.class);
    }
}
