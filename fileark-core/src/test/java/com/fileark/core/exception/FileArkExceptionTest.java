package com.fileark.core.exception;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileArkExceptionTest {

    @Test
    void preservesCodeDetailAndCause() {
        IOException cause = new IOException("disk full");
        FileArkException ex = new FileArkException(ErrorCode.INSUFFICIENT_SPACE, "空间不足", "/data", cause);

        assertThat(ex.code()).isEqualTo(ErrorCode.INSUFFICIENT_SPACE);
        assertThat(ex.getMessage()).isEqualTo("空间不足");
        assertThat(ex.detail()).isEqualTo("/data");
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    void rejectsNullErrorCode() {
        assertThatThrownBy(() -> new FileArkException(null, "msg"))
                .isInstanceOf(NullPointerException.class);
    }
}
