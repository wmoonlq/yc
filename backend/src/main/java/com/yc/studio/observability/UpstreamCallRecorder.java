package com.yc.studio.observability;

import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/**
 * 上游调用留痕的落库入口。
 * <p>关键约束：留痕是旁路能力，<b>写库失败只能记日志，绝不能让上游调用因此失败</b>。
 * 因此这里用独立事务（REQUIRES_NEW）并通过 {@link TransactionTemplate} 在 try 块内提交，
 * 避免提交阶段的异常逃逸到上游方法，也避免把调用方的事务标记为 rollback-only。
 */
@Slf4j
@Service
public class UpstreamCallRecorder {

    private static final int TRACE_ID_MAX = 32;
    private static final int ENDPOINT_MAX = 120;
    private static final int ERROR_CODE_MAX = 64;

    private final UpstreamCallLogRepository logs;
    private final TransactionTemplate newTransaction;

    public UpstreamCallRecorder(UpstreamCallLogRepository logs, PlatformTransactionManager transactionManager) {
        this.logs = logs;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void record(String endpoint, int httpStatus, long durationMs, String errorCode) {
        try {
            UpstreamCallLog row = new UpstreamCallLog();
            row.setTraceId(truncate(MDC.get("traceId"), TRACE_ID_MAX));
            row.setEndpoint(truncate(endpoint, ENDPOINT_MAX));
            row.setHttpStatus(httpStatus);
            row.setDurationMs((int) Math.min(Math.max(durationMs, 0), Integer.MAX_VALUE));
            row.setErrorCode(truncate(errorCode, ERROR_CODE_MAX));
            row.setCreatedAt(LocalDateTime.now());
            newTransaction.executeWithoutResult(status -> logs.save(row));
        } catch (Exception e) {
            log.warn("upstream call log skipped: endpoint={} status={} cause={}",
                    endpoint, httpStatus, e.getMessage());
        }
    }

    static String truncate(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
