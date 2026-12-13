package com.yc.studio.observability;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 每次上游调用的留痕：按 traceId 可以把一次请求触发的全部上游往返串起来排查。
 * <p>留痕属于旁路能力，写入失败不影响上游调用本身（见 {@link UpstreamCallRecorder}）。
 */
@Entity
@Table(name = "upstream_call_log", indexes = {
        @Index(name = "idx_upstream_call_trace", columnList = "trace_id"),
        @Index(name = "idx_upstream_call_created", columnList = "created_at")
})
@Getter
@Setter
@NoArgsConstructor
public class UpstreamCallLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 请求链路标识；后台轮询等异步线程可能没有，允许为空。 */
    @Column(name = "trace_id", length = 32)
    private String traceId;

    /** 上游端口方法名，如 generate / status / price。 */
    @Column(name = "endpoint", nullable = false, length = 120)
    private String endpoint;

    @Column(name = "http_status", nullable = false)
    private int httpStatus;

    @Column(name = "duration_ms", nullable = false)
    private int durationMs;

    /** ApiException 的业务错误码；成功调用为空。 */
    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
