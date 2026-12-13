package com.yc.studio.generation;

import java.time.LocalDateTime;

public record TaskView(
        String taskId,
        String projectId,
        String nodeId,
        String mediaType,
        String prompt,
        String state,
        String upstreamState,
        String priceEstimateMp,
        String costMp,
        String resultPath,
        String errorCode,
        String errorMessage,
        LocalDateTime createdAt,
        LocalDateTime submittedAt,
        LocalDateTime finishedAt
) {
    public static TaskView of(GenerationTask t, String projectPublicId) {
        return new TaskView(
                t.getTaskId(),
                projectPublicId,
                t.getNodeId(),
                t.getMediaType(),
                t.getPrompt(),
                t.getState(),
                t.getUpstreamState(),
                t.getPriceEstimateMp() == null ? null : String.valueOf(t.getPriceEstimateMp()),
                t.getCostMp() == null ? null : String.valueOf(t.getCostMp()),
                t.getResultPath(),
                t.getErrorCode(),
                t.getErrorMessage(),
                t.getCreatedAt(),
                t.getSubmittedAt(),
                t.getFinishedAt());
    }
}
