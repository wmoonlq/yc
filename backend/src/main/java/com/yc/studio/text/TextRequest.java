package com.yc.studio.text;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "text_request", indexes = {
        @Index(name = "idx_text_owner", columnList = "owner_id,id")
}, uniqueConstraints = @UniqueConstraint(name = "uk_text_request_id", columnNames = "request_id"))
@Getter
@Setter
@NoArgsConstructor
public class TextRequest {

    public static final String STATUS_STREAMING = "STREAMING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_ERROR = "ERROR";
    public static final String STATUS_ABORTED = "ABORTED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, length = 40)
    private String requestId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "provider_id", nullable = false, length = 80)
    private String providerId;

    @Column(name = "model_id", nullable = false, length = 80)
    private String modelId;

    @Column(name = "prompt_bytes", nullable = false)
    private int promptBytes;

    @Column(nullable = false, length = 16)
    private String status = STATUS_STREAMING;

    @Column(name = "answer_text", columnDefinition = "TEXT")
    private String answerText;

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @Column(name = "trace_id", length = 32)
    private String traceId;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt = LocalDateTime.now();

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;
}
