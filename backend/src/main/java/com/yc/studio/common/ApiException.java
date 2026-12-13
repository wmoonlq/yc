package com.yc.studio.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class ApiException extends RuntimeException {

    private final String code;
    private final String category;
    private final HttpStatus status;
    private final String field;
    private final Object detail;

    public ApiException(String code, String category, HttpStatus status, String message) {
        this(code, category, status, message, null, null);
    }

    public ApiException(String code, String category, HttpStatus status, String message, String field, Object detail) {
        super(message);
        this.code = code;
        this.category = category;
        this.status = status;
        this.field = field;
        this.detail = detail;
    }

    public static ApiException validation(String field, String message) {
        return new ApiException("VALIDATION_ERROR", "VALIDATION", HttpStatus.BAD_REQUEST, message, field, null);
    }

    public static ApiException validation(String field, String code, String message, Object detail) {
        return new ApiException(code, "VALIDATION", HttpStatus.BAD_REQUEST, message, field, detail);
    }

    public static ApiException notFound(String what) {
        return new ApiException("RESOURCE_NOT_FOUND", "VALIDATION", HttpStatus.NOT_FOUND, what + "不存在");
    }

    public static ApiException unauthorized(String message) {
        return new ApiException("UNAUTHORIZED", "AUTH", HttpStatus.UNAUTHORIZED, message);
    }

    public static ApiException auth(String code, String message) {
        return new ApiException(code, "AUTH", HttpStatus.UNAUTHORIZED, message);
    }

    public static ApiException forbidden(String code, String message) {
        return new ApiException(code, "AUTH", HttpStatus.FORBIDDEN, message);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(code, "UPSTREAM_BUSINESS", HttpStatus.CONFLICT, message);
    }

    public static ApiException conflict(String code, String message, Object detail) {
        return new ApiException(code, "UPSTREAM_BUSINESS", HttpStatus.CONFLICT, message, null, detail);
    }

    public static ApiException quota(String code, String message, Object detail) {
        return new ApiException(code, "QUOTA", HttpStatus.TOO_MANY_REQUESTS, message, null, detail);
    }

    public static ApiException platform(String code, String message) {
        return new ApiException(code, "QUOTA", HttpStatus.SERVICE_UNAVAILABLE, message);
    }

    public static ApiException upstream(String code, String message) {
        return new ApiException(code, "UPSTREAM_BUSINESS", HttpStatus.BAD_GATEWAY, message);
    }
}
