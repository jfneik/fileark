package com.fileark.web.api;

import com.fileark.core.exception.FileArkException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

/** 全局异常处理，统一返回 {code, message, detail} */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(FileArkException.class)
    public ResponseEntity<Map<String, String>> fileArk(FileArkException e) {
        log.warn("业务异常: code={}, message={}, detail={}", e.code(), e.getMessage(), e.detail());
        return ResponseEntity.status(statusOf(e.code().name()))
                .body(Map.of("code", e.code().name(),
                        "message", e.getMessage() == null ? "" : e.getMessage(),
                        "detail", e.detail() == null ? "" : e.detail()));
    }

    @ExceptionHandler({
            IllegalArgumentException.class,
            MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<Map<String, String>> badRequest(Exception e) {
        log.debug("请求参数不合法: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("code", "INVALID_REQUEST",
                        "message", e.getMessage() == null ? "请求参数不合法" : e.getMessage(),
                        "detail", ""));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, String>> notFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("code", "INVALID_PATH", "message", "资源不存在", "detail", ""));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, String>> methodNotAllowed(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(Map.of("code", "INVALID_REQUEST", "message", "不支持的请求方法: " + e.getMethod(), "detail", ""));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> unknown(Exception e) {
        log.error("未处理异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("code", "IO_ERROR", "message", "服务器内部错误", "detail", ""));
    }

    private static HttpStatus statusOf(String code) {
        return switch (code) {
            case "INVALID_REQUEST", "INVALID_PATH" -> HttpStatus.BAD_REQUEST;
            case "IO_ERROR" -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.CONFLICT;
        };
    }
}
