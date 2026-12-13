package com.yc.studio.upstream;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 上游能力的唯一出口。目前有两种实现：
 * <ul>
 *   <li>{@link MockUpstream} —— 默认，供无网络环境下演示完整链路</li>
 *   <li>{@link HttpUpstream} —— 真实上游，待内网打通后切换 {@code yc.upstream.mode=http}</li>
 * </ul>
 * 业务层只依赖本接口，不感知实现。
 */
public interface UpstreamPort {

    String mode();

    boolean healthy();

    List<ModelDef> models();

    PriceResult price(PriceReq req);

    SubmitResult generate(GenRequest req);

    /** 上游状态查询按项目维度批量进行。 */
    Map<String, TaskStatus> status(String projectUpstreamId, Collection<String> taskIds);

    void cancel(String projectUpstreamId, String taskId);

    PointsSnapshot points();

    String createProject(String name, String ratio, String resolution, String styleJson);

    void deleteProject(String upstreamId);

    void writeCanvas(String upstreamId, String canvasJson);

    /** 文本流：阻塞式消费上游事件（调用方负责放进独立线程池）。 */
    void textStream(TextCall call, java.util.function.Consumer<SseEvent> sink);

    /** 读项目内文件（产物下载 / 预览）。 */
    byte[] readFile(String projectUpstreamId, String path);

    /** 写项目内文件（参考素材上传）。 */
    void writeFile(String projectUpstreamId, String path, byte[] bytes, String contentType);

    record TextCall(String requestId, String projectUpstreamId, String providerId, String modelId,
                    String prompt, String systemPrompt, List<Map<String, String>> history) {
    }

    record ModelDef(String providerId, String modelId, String capability,
                    List<String> sizes, List<String> ratios,
                    List<String> resolutions, List<Integer> durations, List<String> modes) {
    }

    record PriceReq(String projectUpstreamId, String mediaType, String providerId, String modelId,
                    String size, String resolution, String ratio, Integer duration) {
    }

    record PriceResult(long estimateMp, Integer normalizedDuration, boolean durationAdjusted, String note) {
    }

    record GenRequest(String taskId, String nodeId, String projectUpstreamId, String outputDirectory,
                      String mediaType, String providerId, String modelId, String prompt,
                      String size, String ratio, String resolution, Integer duration, String mode,
                      java.util.List<String> images) {
    }

    record SubmitResult(String taskId, boolean accepted) {
    }

    /** state: running / succeeded / failed / cancelled / interrupted */
    record TaskStatus(String taskId, String state, String resultPath, String message, long costMp) {
    }

    record PointsSnapshot(long balanceMp, long availableMp, long heldMp, long spentMp) {
    }
}
