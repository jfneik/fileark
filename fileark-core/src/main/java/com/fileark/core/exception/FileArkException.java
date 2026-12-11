package com.fileark.core.exception;

import java.util.Objects;

public class FileArkException extends RuntimeException {

    private final ErrorCode code;
    private final String detail;

    public FileArkException(ErrorCode code, String message) {
        this(code, message, null, null);
    }

    public FileArkException(ErrorCode code, String message, String detail) {
        this(code, message, detail, null);
    }

    public FileArkException(ErrorCode code, String message, String detail, Throwable cause) {
        super(message, cause);
        this.code = Objects.requireNonNull(code, "code");
        this.detail = detail;
    }

    public ErrorCode code() {
        return code;
    }

    public String detail() {
        return detail;
    }
}
