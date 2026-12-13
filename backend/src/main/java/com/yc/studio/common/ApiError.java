package com.yc.studio.common;

public record ApiError(
        String code,
        String category,
        String message,
        String field,
        String traceId,
        Object detail
) {
}
