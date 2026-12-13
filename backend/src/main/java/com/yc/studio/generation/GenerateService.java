package com.yc.studio.generation;

import com.yc.studio.billing.QuotaGuard;
import com.yc.studio.catalog.CatalogService;
import com.yc.studio.common.ApiException;
import com.yc.studio.common.Ids;
import com.yc.studio.common.Json;
import com.yc.studio.config.YcProperties;
import com.yc.studio.project.CanvasNode;
import com.yc.studio.project.CanvasService;
import com.yc.studio.project.Project;
import com.yc.studio.project.ProjectService;
import com.yc.studio.upstream.UpstreamPort;
import com.yc.studio.upstream.UpstreamPort.ModelDef;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class GenerateService {

    private final ProjectService projects;
    private final CanvasService canvas;
    private final CatalogService catalog;
    private final ParamValidator validator;
    private final QuotaGuard quotaGuard;
    private final UpstreamPort upstream;
    private final GenerationTaskRepository tasks;
    private final YcProperties props;

    @Transactional
    public TaskView create(Long ownerId, String projectPublicId, ParamValidator.GenerateInput req) {
        Project project = projects.requireOwned(ownerId, projectPublicId);
        CanvasNode node = canvas.requireNode(project, req.nodeId());
        ModelDef model = catalog.find(req.providerId(), req.modelId())
                .orElseThrow(() -> ApiException.validation("modelId",
                        "MODEL_NOT_FOUND", "模型不在可用目录中: " + req.modelId(), null));

        Integer effectiveDuration = validator.validate(node, model, req);

        UpstreamPort.PriceResult price = upstream.price(new UpstreamPort.PriceReq(
                project.getUpstreamId(), req.mediaType(), req.providerId(), req.modelId(),
                req.size(), req.resolution(), req.ratio(), effectiveDuration));
        long estimate = Math.max(0, price.estimateMp());

        long threshold = props.getCost().getConfirmThresholdMp();
        if (estimate > threshold && !Boolean.TRUE.equals(req.confirmed())) {
            throw ApiException.validation("confirmed", "CONFIRM_REQUIRED",
                    "本次预估 " + points(estimate) + " 积分，超过确认阈值 " + points(threshold) + "，请确认后提交",
                    Map.of("estimateMp", estimate, "thresholdMp", threshold));
        }

        // 节点互斥优先于并发闸门：同节点的冲突语义更精确（C-10 / FR-016）
        String activeKey = CanvasService.activeKey(project, node.getNodeId());
        if (tasks.existsByActiveNodeKey(activeKey)) {
            throw ApiException.conflict("NODE_BUSY", "该节点正在生成中，请等待完成或换一个节点");
        }

        quotaGuard.check(ownerId, req.mediaType(), estimate);

        String taskId = Ids.ulid();
        String hash = sha256(Json.write(req));

        GenerationTask task = new GenerationTask();
        task.setTaskId(taskId);
        task.setOwnerId(ownerId);
        task.setProjectId(project.getId());
        task.setNodeId(node.getNodeId());
        task.setActiveNodeKey(CanvasService.activeKey(project, node.getNodeId()));
        task.setMediaType(req.mediaType());
        task.setProviderId(req.providerId());
        task.setModelId(req.modelId());
        task.setRequestJson(Json.write(req));
        task.setPrompt(req.prompt() != null && req.prompt().length() > 500
                ? req.prompt().substring(0, 500) : req.prompt());
        task.setRequestHash(hash);
        task.setState(GenerationTask.STATE_SUBMITTING);
        task.setSubmitState("SUBMITTING");
        task.setPriceEstimateMp(estimate);
        task.setAttempts(0);
        task.setFailStreak(0);
        task.setNextPollAt(LocalDateTime.now());
        task.setTraceId(org.slf4j.MDC.get("traceId"));

        try {
            tasks.saveAndFlush(task);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("NODE_BUSY", "该节点正在生成中，请等待完成或换一个节点");
        }

        try {
            upstream.generate(new UpstreamPort.GenRequest(
                    taskId, node.getNodeId(), project.getUpstreamId(), "assets/" + node.getNodeId(),
                    req.mediaType(), req.providerId(), req.modelId(), req.prompt(),
                    req.size(), req.ratio(), req.resolution(), effectiveDuration, req.mode(), req.images()));
            task.setState(GenerationTask.STATE_RUNNING);
            task.setSubmitState("SUBMITTED");
            task.setUpstreamState("running");
            task.setSubmittedAt(LocalDateTime.now());
            task.setNextPollAt(LocalDateTime.now().plusSeconds(2));
            log.info("task submitted id={} node={} type={} estimate={}mp", taskId, node.getNodeId(),
                    req.mediaType(), estimate);
        } catch (Exception e) {
            // 提交结果未知：不重发，交给轮询确认（幂等保护）
            task.setState(GenerationTask.STATE_SUBMIT_UNKNOWN);
            task.setSubmitState("SUBMIT_UNKNOWN");
            task.setErrorCode("SUBMIT_UNKNOWN");
            task.setErrorMessage(trim(e.getMessage()));
            task.setNextPollAt(LocalDateTime.now().plusSeconds(3));
            log.warn("task submit unknown id={} err={}", taskId, e.getMessage());
        }
        return TaskView.of(task, project.getPublicId());
    }

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String trim(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 900 ? s.substring(0, 900) : s;
    }

    private static String points(long mp) {
        return String.format("%.3f", mp / 1000.0);
    }
}
