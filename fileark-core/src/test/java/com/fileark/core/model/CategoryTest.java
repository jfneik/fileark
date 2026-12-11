package com.fileark.core.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "application/octet-stream", "unknown/type"})
    void returnsOtherForNullBlankOrUnknown(String mime) {
        assertThat(Category.fromMime(mime)).isEqualTo(Category.OTHER);
    }

    @ParameterizedTest
    @CsvSource({
            "image/png, IMAGE",
            "IMAGE/JPEG; charset=binary, IMAGE",
            "video/mp4, VIDEO",
            "audio/mpeg, AUDIO",
            "text/plain; charset=UTF-8, DOCUMENT",
            "text/markdown, DOCUMENT",
            "application/pdf, DOCUMENT",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document, DOCUMENT",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet, DOCUMENT",
            "application/vnd.oasis.opendocument.text, DOCUMENT",
            "text/x-java-source, CODE",
            "text/javascript; charset=utf-8, CODE",
            "application/json, CODE",
            "application/x-yaml, CODE",
            "application/zip, ARCHIVE",
            "application/x-7z-compressed, ARCHIVE",
            "application/zstd, ARCHIVE"
    })
    void classifiesKnownMimeTypes(String mime, Category expected) {
        assertThat(Category.fromMime(mime)).isEqualTo(expected);
    }

    @Test
    void stripsParametersAndNormalizesCase() {
        assertThat(Category.fromMime("  Application/PDF ; version=1.7 ")).isEqualTo(Category.DOCUMENT);
    }
}
