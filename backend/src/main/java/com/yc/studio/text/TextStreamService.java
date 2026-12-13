package com.yc.studio.text;

import com.yc.studio.catalog.CatalogService;
import com.yc.studio.common.ApiException;
import com.yc.studio.common.Ids;
import com.yc.studio.common.Json;
import com.yc.studio.project.Project;
import com.yc.studio.project.ProjectService;
import com.yc.studio.upstream.UpstreamPort;
import com.yc.studio.upstream.UpstreamPort.ModelDef;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class TextStreamService {

    private static final long TIMEOUT_MS = 600_000L;
    private static final int MAX_PROMPT_BYTES = 128_000;

    private final ProjectService projects;
    private final CatalogService catalog;
    private final UpstreamPort upstream;
    private final TextRequestRepository repository;
    private final ThreadPoolTaskExecutor sseExecutor;

    public record Req(String providerId, String modelId, String prompt, String systemPrompt,
                      List<Map<String, String>> history) {
    }

    public SseEmitter stream(Long ownerId, String projectPublicId, Req req) {
        Project project = projects.requireOwned(ownerId, projectPublicId);
        if (req.prompt() == null || req.prompt().isBlank()) {
            throw ApiException.validation("prompt", "提示词不能为空");
        }
        int promptBytes = req.prompt().getBytes(StandardCharsets.UTF_8).length;
        if (promptBytes > MAX_PROMPT_BYTES) {
            throw ApiException.validation("prompt", "PROMPT_TOO_LONG",
                    "提示词超过 " + MAX_PROMPT_BYTES + " 字节上限", null);
        }
        ModelDef model = catalog.find(req.providerId(), req.modelId())
                .orElseThrow(() -> ApiException.validation("modelId", "MODEL_NOT_FOUND",
                        "模型不在可用目录中: " + req.modelId(), null));
        if (!"text".equals(model.capability())) {
            throw ApiException.validation("providerId", "选定模型不支持文本能力");
        }

        String requestId = Ids.ulid();
        TextRequest entity = new TextRequest();
        entity.setRequestId(requestId);
        entity.setOwnerId(ownerId);
        entity.setProjectId(project.getId());
        entity.setProviderId(req.providerId());
        entity.setModelId(req.modelId());
        entity.setPromptBytes(promptBytes);
        entity.setStatus(TextRequest.STATUS_STREAMING);
        entity.setTraceId(MDC.get("traceId"));
        repository.save(entity);

        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        StringBuilder acc = new StringBuilder();
        AtomicBoolean settled = new AtomicBoolean(false);
        AtomicBoolean clientGone = new AtomicBoolean(false);

        emitter.onTimeout(() -> clientGone.set(true));
        emitter.onError(e -> clientGone.set(true));

        sseExecutor.execute(() -> {
            try {
                upstream.textStream(new UpstreamPort.TextCall(
                                requestId, project.getUpstreamId(), req.providerId(), req.modelId(),
                                req.prompt(), req.systemPrompt(), req.history()),
                        event -> {
                            switch (event.type()) {
                                case "text" -> {
                                    acc.append(event.delta());
                                    send(emitter, Map.of("type", "text", "delta", nullSafe(event.delta())));
                                }
                                case "reset" -> {
                                    acc.setLength(0);
                                    send(emitter, Map.of("type", "reset"));
                                }
                                case "done" -> {
                                    String answer = event.answer();
                                    if (answer != null && !answer.isEmpty()) {
                                        acc.setLength(0);
                                        acc.append(answer);
                                    }
                                    send(emitter, Map.of("type", "done",
                                            "answer", nullSafe(answer), "requestId", requestId));
                                }
                                case "error" -> send(emitter, Map.of("type", "error",
                                        "notice", nullSafe(event.notice())));
                                default -> {
                                    // 未知事件忽略
                                }
                            }
                        });
                if (settled.compareAndSet(false, true)) {
                    finish(entity, TextRequest.STATUS_DONE, acc.toString(), null);
                    emitter.complete();
                }
            } catch (Exception e) {
                if (settled.compareAndSet(false, true)) {
                    String status = clientGone.get() ? TextRequest.STATUS_ABORTED : TextRequest.STATUS_ERROR;
                    finish(entity, status, acc.toString(), e.getMessage());
                    try {
                        send(emitter, Map.of("type", "error", "notice", "文本流中断: " + e.getMessage()));
                    } catch (Exception ignored) {
                        // 客户端已断开
                    }
                    emitter.complete();
                }
                log.warn("text stream ended abnormally requestId={} err={}", requestId, e.getMessage());
            }
        });

        return emitter;
    }

    private void finish(TextRequest entity, String status, String answer, String error) {
        entity.setStatus(status);
        entity.setAnswerText(answer);
        entity.setErrorMessage(error == null ? null : (error.length() > 500 ? error.substring(0, 500) : error));
        entity.setFinishedAt(LocalDateTime.now());
        repository.save(entity);
    }

    private void send(SseEmitter emitter, Object payload) {
        try {
            emitter.send(SseEmitter.event().data(Json.write(payload)));
        } catch (IOException e) {
            throw new IllegalStateException("client disconnected", e);
        }
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }
}
