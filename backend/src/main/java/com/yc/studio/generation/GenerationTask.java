package com.yc.studio.generation;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "generation_task", indexes = {
        @Index(name = "idx_task_poll", columnList = "state,next_poll_at"),
        @Index(name = "idx_task_owner", columnList = "owner_id,id"),
        @Index(name = "idx_task_project", columnList = "project_id")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_task_task_id", columnNames = "task_id"),
        @UniqueConstraint(name = "uk_task_active_node", columnNames = "active_node_key")
})
@Getter
@Setter
@NoArgsConstructor
public class GenerationTask {

    public static final String STATE_SUBMITTING = "SUBMITTING";
    public static final String STATE_RUNNING = "RUNNING";
    public static final String STATE_SUCCEEDED = "SUCCEEDED";
    public static final String STATE_FAILED = "FAILED";
    public static final String STATE_CANCELLED = "CANCELLED";
    public static final String STATE_INTERRUPTED = "INTERRUPTED";
    public static final String STATE_SUBMIT_UNKNOWN = "SUBMIT_UNKNOWN";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id", nullable = false, length = 40)
    private String taskId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "node_id", nullable = false, length = 64)
    private String nodeId;

    /** 活跃时 = nodeId，终结置 NULL；唯一索引保证"一节点一活跃任务"。 */
    @Column(name = "active_node_key", length = 64)
    private String activeNodeKey;

    @Column(name = "media_type", nullable = false, length = 8)
    private String mediaType;

    @Column(name = "provider_id", nullable = false, length = 80)
    private String providerId;

    @Column(name = "model_id", nullable = false, length = 80)
    private String modelId;

    @Column(name = "request_json", columnDefinition = "TEXT")
    private String requestJson;

    /** 冗余存储提示词，供卡片列表直接展示，避免解析 requestJson。 */
    @Column(length = 512)
    private String prompt;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(nullable = false, length = 20)
    private String state = STATE_SUBMITTING;

    @Column(name = "submit_state", length = 20)
    private String submitState = "CREATED";

    @Column(name = "upstream_state", length = 20)
    private String upstreamState;

    @Column(name = "price_estimate_mp")
    private Long priceEstimateMp;

    @Column(name = "cost_mp")
    private Long costMp;

    @Column(name = "result_path", length = 512)
    private String resultPath;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", length = 1024)
    private String errorMessage;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "fail_streak", nullable = false)
    private int failStreak;

    @Column(name = "next_poll_at")
    private LocalDateTime nextPollAt;

    @Column(name = "last_poll_at")
    private LocalDateTime lastPollAt;

    @Column(name = "trace_id", length = 32)
    private String traceId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    public boolean isTerminal() {
        return STATE_SUCCEEDED.equals(state) || STATE_FAILED.equals(state)
                || STATE_CANCELLED.equals(state) || STATE_INTERRUPTED.equals(state);
    }
}
