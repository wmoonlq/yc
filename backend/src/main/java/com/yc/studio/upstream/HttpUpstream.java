package com.yc.studio.upstream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yc.studio.common.ApiException;
import com.yc.studio.common.Json;
import com.yc.studio.config.YcProperties;
import com.yc.studio.observability.UpstreamCallRecorder;
import com.yc.studio.observability.UpstreamCallSupport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/**
 * 真实上游客户端。仅在 {@code yc.upstream.mode=http} 时启用。
 * <p>注意：上游响应字段存在未文档化部分（G-01），这里采用宽松解析并提供降级默认值；
 * 网络打通后需按 {@code quickstart.md} 的 K-01~K-10 逐条校准。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "yc.upstream.mode", havingValue = "http")
public class HttpUpstream extends UpstreamCallSupport implements UpstreamPort {

    private static final List<String> IMAGE_RATIOS = List.of("16:9", "9:16", "1:1", "4:3", "3:4", "3:2", "2:3");

    private final YcProperties props;
    private final HttpClient http;
    private final Object loginLock = new Object();
    private volatile boolean loggedIn;

    public HttpUpstream(YcProperties props, UpstreamCallRecorder recorder) {
        super(recorder);
        this.props = props;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(props.getUpstream().getConnectTimeoutMs()))
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .build();
    }

    @Override
    public String mode() {
        return "http";
    }

    @Override
    public boolean healthy() {
        try {
            request("GET", "/api/health", null, null);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public List<ModelDef> models() {
        return call("models", this::loadModels);
    }

    private List<ModelDef> loadModels() {
        JsonNode root = request("GET", "/api/creator-models?available=1", null, null);
        JsonNode arr = root.isArray() ? root : root.path("data");
        List<ModelDef> list = new ArrayList<>();
        if (!arr.isArray()) {
            return list;
        }
        for (JsonNode n : arr) {
            String capability = text(n, "capability");
            List<String> sizes = strings(n.path("sizes"),
                    "image".equals(capability) ? List.of("1K", "2K") : List.of());
            List<String> ratios = strings(n.path("ratios"),
                    "video".equals(capability) ? List.of("16:9", "9:16", "1:1") :
                            ("image".equals(capability) ? IMAGE_RATIOS : List.of()));
            list.add(new ModelDef(
                    text(n, "providerId"),
                    text(n, "modelName"),
                    capability,
                    sizes,
                    ratios,
                    strings(n.path("supportedResolutions"), List.of()),
                    ints(n.path("videoDurations")),
                    strings(n.path("generationModes"), List.of())));
        }
        return list;
    }

    @Override
    public PriceResult price(PriceReq req) {
        return call("price", () -> doPrice(req));
    }

    private PriceResult doPrice(PriceReq req) {
        ObjectNode body = Json.MAPPER.createObjectNode();
        body.put("mediaType", req.mediaType());
        body.put("providerId", req.providerId());
        body.put("modelId", req.modelId());
        putIfPresent(body, "size", req.size());
        putIfPresent(body, "ratio", req.ratio());
        putIfPresent(body, "resolution", req.resolution());
        if (req.duration() != null) {
            body.put("duration", req.duration());
        }
        JsonNode root = request("POST",
                "/api/projects/" + req.projectUpstreamId() + "/canvas-ai?op=price", body, null);
        JsonNode data = root.has("data") ? root.path("data") : root;
        long estimate = firstLong(data, 0, "estimateMp", "priceMp", "pointsMp", "estimate", "price");
        Integer normalized = data.has("normalizedDuration") ? data.path("normalizedDuration").asInt() : req.duration();
        boolean adjusted = normalized != null && req.duration() != null && !normalized.equals(req.duration());
        String note = text(data, "note");
        return new PriceResult(estimate, normalized, adjusted, note);
    }

    @Override
    public SubmitResult generate(GenRequest req) {
        return call("generate", () -> doGenerate(req));
    }

    private SubmitResult doGenerate(GenRequest req) {
        ObjectNode body = Json.MAPPER.createObjectNode();
        body.put("taskId", req.taskId());
        body.put("nodeId", req.nodeId());
        body.put("canvasPath", "workspace.json");
        body.put("outputDirectory", req.outputDirectory());
        body.put("mediaType", req.mediaType());
        body.put("providerId", req.providerId());
        body.put("modelId", req.modelId());
        body.put("prompt", req.prompt());
        putIfPresent(body, "size", req.size());
        putIfPresent(body, "ratio", req.ratio());
        putIfPresent(body, "resolution", req.resolution());
        if (req.duration() != null) {
            body.put("duration", req.duration());
        }
        putIfPresent(body, "mode", req.mode());
        if (req.images() != null && !req.images().isEmpty()) {
            ArrayNode images = body.putArray("images");
            for (String path : req.images()) {
                ObjectNode item = images.addObject();
                item.put("path", path);
                item.put("mimeType", guessMime(path));
            }
        }

        JsonNode root = request("POST",
                "/api/projects/" + req.projectUpstreamId() + "/canvas-ai?op=generate", body, null);
        JsonNode data = root.has("data") ? root.path("data") : root;
        String taskId = firstText(data, req.taskId(), "taskId", "id");
        return new SubmitResult(taskId, true);
    }

    @Override
    public Map<String, TaskStatus> status(String projectUpstreamId, Collection<String> taskIds) {
        return call("status", () -> doStatus(projectUpstreamId, taskIds));
    }

    private Map<String, TaskStatus> doStatus(String projectUpstreamId, Collection<String> taskIds) {
        Map<String, TaskStatus> result = new HashMap<>();
        if (taskIds == null || taskIds.isEmpty()) {
            return result;
        }
        ObjectNode body = Json.MAPPER.createObjectNode();
        ArrayNode ids = body.putArray("taskIds");
        taskIds.forEach(ids::add);
        JsonNode root = request("POST",
                "/api/projects/" + projectUpstreamId + "/canvas-ai?op=status", body, null);
        JsonNode arr = root.path("data");
        if (!arr.isArray() && root.isArray()) {
            arr = root;
        }
        if (!arr.isArray()) {
            return result;
        }
        for (JsonNode item : arr) {
            String taskId = text(item, "taskId");
            if (taskId == null) {
                continue;
            }
            String state = text(item, "state");
            JsonNode res = item.path("result");
            String message = text(res, "message");
            String path = null;
            JsonNode dataArr = res.path("data");
            if (dataArr.isArray() && dataArr.size() > 0) {
                path = text(dataArr.get(0), "path");
            }
            long cost = firstLong(item, 0, "costMp", "cost", "points");
            result.put(taskId, new TaskStatus(taskId, state, path, message, cost));
        }
        return result;
    }

    @Override
    public void cancel(String projectUpstreamId, String taskId) {
        run("cancel", () -> doCancel(projectUpstreamId, taskId));
    }

    private void doCancel(String projectUpstreamId, String taskId) {
        ObjectNode body = Json.MAPPER.createObjectNode();
        body.put("taskId", taskId);
        request("POST", "/api/projects/" + projectUpstreamId + "/canvas-ai?op=cancel", body, null);
    }

    @Override
    public PointsSnapshot points() {
        return call("points", this::loadPoints);
    }

    private PointsSnapshot loadPoints() {
        JsonNode root = request("GET", "/api/points?view=profile", null, null);
        JsonNode data = root.has("data") ? root.path("data") : root;
        return new PointsSnapshot(
                firstLong(data, 0, "balance", "balanceMp"),
                firstLong(data, 0, "available", "availableMp"),
                firstLong(data, 0, "held", "heldMp"),
                firstLong(data, 0, "spent", "spentMp"));
    }

    @Override
    public String createProject(String name, String ratio, String resolution, String styleJson) {
        return call("createProject", () -> doCreateProject(name, ratio, resolution, styleJson));
    }

    private String doCreateProject(String name, String ratio, String resolution, String styleJson) {
        ObjectNode body = Json.MAPPER.createObjectNode();
        body.put("name", name);
        body.put("mode", "manual");
        body.put("ratio", ratio);
        body.put("resolution", resolution);
        body.set("style", Json.MAPPER.createObjectNode());
        JsonNode root = request("POST", "/api/projects", body, null);
        JsonNode data = root.has("data") ? root.path("data") : root;
        return firstText(data, null, "id", "projectId");
    }

    @Override
    public void deleteProject(String upstreamId) {
        run("deleteProject", () -> doDeleteProject(upstreamId));
    }

    private void doDeleteProject(String upstreamId) {
        request("DELETE", "/api/projects/" + upstreamId, null, null);
    }

    @Override
    public void writeCanvas(String upstreamId, String canvasJson) {
        run("writeCanvas", () -> doWriteCanvas(upstreamId, canvasJson));
    }

    private void doWriteCanvas(String upstreamId, String canvasJson) {
        request("PUT", "/api/projects/" + upstreamId + "/canvas-runtime?op=write&path=workspace.json",
                canvasJson, null);
    }

    @Override
    public void textStream(TextCall call, java.util.function.Consumer<SseEvent> sink) {
        run("textStream", () -> doTextStream(call, sink));
    }

    private void doTextStream(TextCall call, java.util.function.Consumer<SseEvent> sink) {
        try {
            ensureLogin();
            ObjectNode body = Json.MAPPER.createObjectNode();
            body.put("requestId", call.requestId());
            body.put("providerId", call.providerId());
            body.put("modelId", call.modelId());
            body.put("prompt", call.prompt());
            ObjectNode ctx = body.putObject("context");
            if (call.systemPrompt() != null && !call.systemPrompt().isBlank()) {
                ctx.put("systemPrompt", call.systemPrompt());
            }
            ArrayNode messages = ctx.putArray("messages");
            if (call.history() != null) {
                for (Map<String, String> m : call.history()) {
                    ObjectNode msg = messages.addObject();
                    msg.put("role", m.getOrDefault("role", "user"));
                    msg.put("content", m.getOrDefault("content", ""));
                }
            }

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(props.getUpstream().getBaseUrl()
                            + "/api/projects/" + call.projectUpstreamId() + "/canvas-ai?op=text"))
                    .timeout(Duration.ofMinutes(10))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(Json.write(body), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<java.util.stream.Stream<String>> response =
                    http.send(request, HttpResponse.BodyHandlers.ofLines());
            observeStatus(response.statusCode());
            if (response.statusCode() >= 400) {
                throw ApiException.upstream("UPSTREAM_ERROR",
                        "文本流返回 " + response.statusCode());
            }
            try (java.util.stream.Stream<String> lines = response.body()) {
                lines.forEach(line -> {
                    if (line == null || !line.startsWith("data:")) {
                        return;
                    }
                    String payload = line.substring(5).trim();
                    if (payload.isEmpty() || "[DONE]".equals(payload)) {
                        return;
                    }
                    try {
                        JsonNode node = Json.MAPPER.readTree(payload);
                        JsonNode ev = node.has("event") ? node.path("event") : node;
                        String type = text(ev, "type");
                        if (type == null) {
                            return;
                        }
                        switch (type) {
                            case "text" -> sink.accept(SseEvent.text(nonNull(text(ev, "delta"))));
                            case "reset" -> sink.accept(SseEvent.reset());
                            case "done" -> sink.accept(SseEvent.done(text(ev, "answer")));
                            case "error" -> sink.accept(SseEvent.error(text(ev, "notice")));
                            default -> {
                                // 未知事件忽略，保持前向兼容
                            }
                        }
                    } catch (Exception ignored) {
                        // 单行解析失败不影响后续事件
                    }
                });
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.upstream("UPSTREAM_UNAVAILABLE", "文本流调用失败: " + e.getMessage());
        }
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static String guessMime(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".wav")) return "audio/wav";
        return "application/octet-stream";
    }

    @Override
    public byte[] readFile(String projectUpstreamId, String path) {
        return call("readFile", () -> doReadFile(projectUpstreamId, path));
    }

    private byte[] doReadFile(String projectUpstreamId, String path) {
        try {
            ensureLogin();
            String encoded = java.net.URLEncoder.encode(path, StandardCharsets.UTF_8).replace("+", "%20");
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(props.getUpstream().getBaseUrl() + "/api/projects/"
                            + projectUpstreamId + "/canvas-runtime?op=read&path=" + encoded))
                    .timeout(Duration.ofMillis(props.getUpstream().getReadTimeoutMs()))
                    .GET()
                    .build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            observeStatus(response.statusCode());
            if (response.statusCode() >= 400) {
                throw ApiException.upstream("UPSTREAM_ERROR", "读取文件失败: HTTP " + response.statusCode());
            }
            return response.body();
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.upstream("UPSTREAM_UNAVAILABLE", "读取文件失败: " + e.getMessage());
        }
    }

    @Override
    public void writeFile(String projectUpstreamId, String path, byte[] bytes, String contentType) {
        run("writeFile", () -> doWriteFile(projectUpstreamId, path, bytes, contentType));
    }

    private void doWriteFile(String projectUpstreamId, String path, byte[] bytes, String contentType) {
        try {
            ensureLogin();
            String encoded = java.net.URLEncoder.encode(path, StandardCharsets.UTF_8).replace("+", "%20");
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(props.getUpstream().getBaseUrl() + "/api/projects/"
                            + projectUpstreamId + "/canvas-runtime?op=write&path=" + encoded))
                    .timeout(Duration.ofMillis(props.getUpstream().getReadTimeoutMs()))
                    .header("Content-Type", contentType == null ? "application/octet-stream" : contentType)
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes))
                    .build();
            HttpResponse<String> response = http.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            observeStatus(response.statusCode());
            if (response.statusCode() >= 400) {
                throw ApiException.upstream("UPSTREAM_ERROR", "写入文件失败: HTTP " + response.statusCode());
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.upstream("UPSTREAM_UNAVAILABLE", "写入文件失败: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- http core

    private void ensureLogin() {
        if (loggedIn) {
            return;
        }
        synchronized (loginLock) {
            if (loggedIn) {
                return;
            }
            ObjectNode body = Json.MAPPER.createObjectNode();
            body.put("username", props.getUpstream().getUsername());
            body.put("password", props.getUpstream().getPassword());
            JsonNode root = raw("POST", "/api/account/login", Json.write(body), null);
            if (root == null) {
                throw ApiException.upstream("UPSTREAM_LOGIN_FAILED", "上游登录失败");
            }
            loggedIn = true;
            log.info("upstream login ok: {}", props.getUpstream().getUsername());
        }
    }

    private JsonNode request(String method, String path, Object body, String accept) {
        try {
            ensureLogin();
            JsonNode node = raw(method, path, body, accept);
            if (node != null) {
                return node;
            }
            // 401/403 → 会话失效，重登一次后重放
            synchronized (loginLock) {
                loggedIn = false;
            }
            ensureLogin();
            JsonNode retry = raw(method, path, body, accept);
            if (retry != null) {
                return retry;
            }
            throw ApiException.auth("AUTH_EXPIRED", "上游会话重建后仍失败");
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.upstream("UPSTREAM_UNAVAILABLE", "上游调用失败: " + e.getMessage());
        }
    }

    /** 返回 null 表示需要重新登录（401/403）；其余错误直接抛出。 */
    private JsonNode raw(String method, String path, Object body, String accept) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(props.getUpstream().getBaseUrl() + path))
                    .timeout(Duration.ofMillis(props.getUpstream().getReadTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("Accept", accept == null ? "application/json" : accept);
            String payload = body == null ? null : (body instanceof String s ? s : Json.write(body));
            if (payload == null) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
            }
            HttpResponse<String> res = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int code = res.statusCode();
            observeStatus(code);
            if (code == 401 || code == 403) {
                return null;
            }
            if (code >= 400) {
                String msg = res.body();
                try {
                    JsonNode err = Json.MAPPER.readTree(res.body());
                    msg = firstText(err, res.body(), "error", "message");
                } catch (Exception ignored) {
                    // keep raw body
                }
                throw ApiException.upstream("UPSTREAM_ERROR", "上游返回 " + code + ": " + msg);
            }
            String text = res.body();
            return text == null || text.isBlank() ? Json.MAPPER.createObjectNode() : Json.MAPPER.readTree(text);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.upstream("UPSTREAM_UNAVAILABLE", "上游不可达: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- helpers

    private static void putIfPresent(ObjectNode node, String field, String value) {
        if (value != null && !value.isBlank()) {
            node.put(field, value);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String firstText(JsonNode node, String fallback, String... fields) {
        for (String f : fields) {
            String v = text(node, f);
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return fallback;
    }

    private static long firstLong(JsonNode node, long fallback, String... fields) {
        for (String f : fields) {
            JsonNode v = node.get(f);
            if (v == null || v.isNull()) {
                continue;
            }
            if (v.isNumber()) {
                return v.asLong();
            }
            try {
                return Long.parseLong(v.asText());
            } catch (NumberFormatException ignored) {
                // try next
            }
        }
        return fallback;
    }

    private static List<String> strings(JsonNode arr, List<String> fallback) {
        if (arr == null || !arr.isArray() || arr.size() == 0) {
            return fallback;
        }
        List<String> out = new ArrayList<>();
        arr.forEach(n -> out.add(n.asText()));
        return out;
    }

    private static List<Integer> ints(JsonNode arr) {
        if (arr == null || !arr.isArray()) {
            return List.of();
        }
        List<Integer> out = new ArrayList<>();
        arr.forEach(n -> out.add(n.asInt()));
        return out;
    }
}
