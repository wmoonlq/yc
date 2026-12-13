package com.yc.studio.observability;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.yc.studio.common.ApiException;
import com.yc.studio.common.Current;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/** 管理端：按 traceId 查看最近的上游调用留痕，便于排查上游故障。 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class UpstreamCallLogController {

    private static final int MAX_LIMIT = 100;

    private final UpstreamCallLogRepository logs;

    /** 固定返回全部字段：errorCode/traceId 为空时也保留键，便于前端稳定渲染。 */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record CallLogView(String endpoint, int httpStatus, int durationMs, String errorCode,
                              String traceId, LocalDateTime createdAt) {
    }

    @GetMapping("/calls")
    public List<CallLogView> recent(@RequestParam(defaultValue = "50") int limit,
                                    HttpServletRequest request) {
        if (!Current.isAdmin(request)) {
            throw ApiException.forbidden("FORBIDDEN", "需要管理员权限");
        }
        int size = Math.min(Math.max(limit, 1), MAX_LIMIT);
        return logs.findTop100ByOrderByIdDesc().stream()
                .limit(size)
                .map(row -> new CallLogView(row.getEndpoint(), row.getHttpStatus(), row.getDurationMs(),
                        row.getErrorCode(), row.getTraceId(), row.getCreatedAt()))
                .toList();
    }
}
