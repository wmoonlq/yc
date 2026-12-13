package com.yc.studio.generation;

import com.yc.studio.common.ApiException;
import com.yc.studio.project.CanvasNode;
import com.yc.studio.upstream.UpstreamPort.ModelDef;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 所有参数在本地校验完毕后才允许提交上游（FR-032/033/034），避免"提交后被上游拒绝"造成的无效请求。
 */
@Component
public class ParamValidator {

    public static final int MAX_PROMPT_BYTES = 128_000;
    public static final int MAX_IMAGES = 9;
    public static final int MAX_AUDIOS = 3;
    public static final int MAX_VIDEOS = 3;

    public record GenerateInput(
            String nodeId, String mediaType, String providerId, String modelId, String prompt,
            String size, String ratio, String resolution, Integer duration, String mode,
            List<String> images, List<String> videos, List<String> audios,
            Boolean confirmed, Boolean confirmedDuration) {
    }

    /** 返回实际生效的时长（视频），非视频返回 null。 */
    public Integer validate(CanvasNode node, ModelDef model, GenerateInput req) {
        if (req.prompt() == null || req.prompt().isBlank()) {
            throw ApiException.validation("prompt", "提示词不能为空");
        }
        if (req.prompt().getBytes(StandardCharsets.UTF_8).length > MAX_PROMPT_BYTES) {
            throw ApiException.validation("prompt", "PROMPT_TOO_LONG",
                    "提示词超过 " + MAX_PROMPT_BYTES + " 字节上限", null);
        }
        if (sizeOf(req.images()) > MAX_IMAGES) {
            throw ApiException.validation("images", "ASSET_LIMIT_EXCEEDED", "参考图片不能超过 " + MAX_IMAGES + " 张", null);
        }
        if (sizeOf(req.audios()) > MAX_AUDIOS) {
            throw ApiException.validation("audios", "ASSET_LIMIT_EXCEEDED", "参考音频不能超过 " + MAX_AUDIOS + " 段", null);
        }
        if (sizeOf(req.videos()) > MAX_VIDEOS) {
            throw ApiException.validation("videos", "ASSET_LIMIT_EXCEEDED", "参考视频不能超过 " + MAX_VIDEOS + " 段", null);
        }

        String mediaType = req.mediaType();
        if (!mediaType.equals(model.capability())) {
            throw ApiException.validation("providerId", "选定模型不支持 " + mediaType + " 能力");
        }

        if ("image".equals(mediaType)) {
            if (!"remote-imageGenerationNode".equals(node.getNodeType())) {
                throw ApiException.validation("nodeId", "图片任务必须使用图片节点");
            }
            String size = req.size() == null ? "1K" : req.size();
            List<String> sizes = model.sizes().isEmpty() ? List.of("1K") : model.sizes();
            if (!sizes.contains(size)) {
                throw ApiException.validation("size", "PARAM_NOT_SUPPORTED",
                        "该模型不支持尺寸 " + size, Map.of("allowed", sizes));
            }
            String ratio = req.ratio() == null ? "16:9" : req.ratio();
            if (!model.ratios().isEmpty() && !model.ratios().contains(ratio)) {
                throw ApiException.validation("ratio", "PARAM_NOT_SUPPORTED",
                        "该模型不支持比例 " + ratio, Map.of("allowed", model.ratios()));
            }
            return null;
        }

        if (!"remote-videoGenerationNode".equals(node.getNodeType())) {
            throw ApiException.validation("nodeId", "视频任务必须使用视频节点");
        }
        String resolution = req.resolution() == null ? "480p" : req.resolution();
        List<String> supported = model.resolutions().isEmpty() ? List.of("480p") : model.resolutions();
        if (!supported.contains(resolution)) {
            throw ApiException.validation("resolution", "PARAM_NOT_SUPPORTED",
                    "该模型不支持分辨率 " + resolution, Map.of("allowed", supported));
        }
        String ratio = req.ratio() == null ? "16:9" : req.ratio();
        if (!model.ratios().isEmpty() && !model.ratios().contains(ratio)) {
            throw ApiException.validation("ratio", "PARAM_NOT_SUPPORTED",
                    "该模型不支持比例 " + ratio, Map.of("allowed", model.ratios()));
        }
        String mode = req.mode() == null ? "text" : req.mode();
        if (!model.modes().isEmpty() && !model.modes().contains(mode)) {
            throw ApiException.validation("mode", "PARAM_NOT_SUPPORTED",
                    "该模型不支持模式 " + mode, Map.of("allowed", model.modes()));
        }
        if ("singleImage".equals(mode) && sizeOf(req.images()) == 0) {
            throw ApiException.validation("images", "首帧模式需要先上传一张首帧图");
        }

        List<Integer> allowed = model.durations().isEmpty()
                ? List.of(4, 5, 8, 10, 12, 15) : model.durations();
        int requested = req.duration() == null ? allowed.get(0) : req.duration();
        if (allowed.contains(requested)) {
            return requested;
        }
        int normalized = allowed.stream().filter(d -> d >= requested).findFirst()
                .orElse(allowed.get(allowed.size() - 1));
        if (!Boolean.TRUE.equals(req.confirmedDuration())) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("allowedDurations", allowed);
            detail.put("normalizedDuration", normalized);
            detail.put("requestedDuration", requested);
            detail.put("note", "该模型不支持 " + requested + " 秒，将按 " + normalized + " 秒计费");
            throw ApiException.validation("duration", "DURATION_NOT_ALLOWED",
                    "时长需为 " + allowed + " 之一；" + requested + " 秒会按 " + normalized + " 秒计费，请确认", detail);
        }
        return normalized;
    }

    private static int sizeOf(List<String> list) {
        return list == null ? 0 : list.size();
    }
}
