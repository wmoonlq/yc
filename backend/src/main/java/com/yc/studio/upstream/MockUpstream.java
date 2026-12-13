package com.yc.studio.upstream;

import com.yc.studio.common.Ids;
import com.yc.studio.observability.UpstreamCallRecorder;
import com.yc.studio.observability.UpstreamCallSupport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 本地模拟上游：形状与真实上游一致，用于在无网络环境下跑通完整链路。
 * <p>约定：prompt 含 {@code [fail]} 时任务失败；含 {@code [interrupt]} 时进入 interrupted。
 * <p>每个 public 方法都通过 {@link UpstreamCallSupport} 留痕，端点为方法名。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "yc.upstream.mode", havingValue = "mock", matchIfMissing = true)
public class MockUpstream extends UpstreamCallSupport implements UpstreamPort {

    private static final List<String> IMAGE_RATIOS =
            List.of("16:9", "9:16", "1:1", "4:3", "3:4", "3:2", "2:3");
    private static final List<String> VIDEO_RATIOS = List.of("16:9", "9:16", "1:1");
    private static final List<Integer> VIDEO_DURATIONS = List.of(4, 5, 8, 10, 12, 15);
    private static final long INITIAL_BALANCE_MP = 10_000_000_000L;

    private final List<ModelDef> catalog = List.of(
            new ModelDef("provider_volc_ark", "deepseek-v4-1-flash-261017", "text",
                    List.of(), List.of(), List.of(), List.of(), List.of()),
            new ModelDef("provider_volc_ark", "doubao-seedream-5-0-flash-260915", "image",
                    List.of("1K", "2K"), IMAGE_RATIOS, List.of(), List.of(), List.of()),
            new ModelDef("provider_6194861c008257e782c29af8981dc578", "qwen-image-2512-v1", "image",
                    List.of("1K", "2K"), IMAGE_RATIOS, List.of(), List.of(), List.of()),
            new ModelDef("provider_f3cde494d02f44d85f9c49249f0c9669", "seedance-2-0-mini", "video",
                    List.of(), VIDEO_RATIOS, List.of("480p", "720p"), VIDEO_DURATIONS,
                    List.of("text", "singleImage", "reference"))
    );

    private final Map<String, MockTask> tasks = new ConcurrentHashMap<>();
    private final Map<String, String> projects = new ConcurrentHashMap<>();
    private final Map<String, String> canvases = new ConcurrentHashMap<>();
    private final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private static final java.nio.file.Path FILE_ROOT =
            java.nio.file.Paths.get("data", "mock-files");
    private final AtomicLong spentMp = new AtomicLong(0);
    private final AtomicLong heldMp = new AtomicLong(0);

    public MockUpstream(UpstreamCallRecorder recorder) {
        super(recorder);
    }

    @Override
    public String mode() {
        return "mock";
    }

    @Override
    public boolean healthy() {
        return true;
    }

    @Override
    public List<ModelDef> models() {
        return call("models", () -> catalog);
    }

    @Override
    public PriceResult price(PriceReq req) {
        return call("price", () -> computePrice(req));
    }

    /** 内部估价不走留痕（generate 会单独记一条 generate），避免一条提交出现两行 price。 */
    private PriceResult computePrice(PriceReq req) {
        if ("video".equals(req.mediaType())) {
            int requested = req.duration() == null ? VIDEO_DURATIONS.get(0) : req.duration();
            int normalized = VIDEO_DURATIONS.stream().filter(d -> d >= requested).findFirst()
                    .orElse(VIDEO_DURATIONS.get(VIDEO_DURATIONS.size() - 1));
            long perSecond = "720p".equals(req.resolution()) ? 580_000L : 290_000L;
            long estimate = perSecond * normalized;
            boolean adjusted = normalized != requested;
            String note = adjusted
                    ? "该模型不支持 " + requested + " 秒，将按 " + normalized + " 秒计费"
                    : "按 " + normalized + " 秒计费";
            return new PriceResult(estimate, normalized, adjusted, note);
        }
        long unit = 0;
        if ("provider_6194861c008257e782c29af8981dc578".equals(req.providerId())) {
            unit = "2K".equals(req.size()) ? 100_000L : 50_000L;
        } else {
            unit = "2K".equals(req.size()) ? 320_000L : 320_000L;
        }
        return new PriceResult(unit, null, false, "按 " + (req.size() == null ? "1K" : req.size()) + " 计费");
    }

    @Override
    public SubmitResult generate(GenRequest req) {
        return call("generate", () -> doGenerate(req));
    }

    private SubmitResult doGenerate(GenRequest req) {
        long estimate = computePrice(new PriceReq(req.projectUpstreamId(), req.mediaType(), req.providerId(),
                req.modelId(), req.size(), req.resolution(), req.ratio(), req.duration())).estimateMp();

        MockTask task = tasks.computeIfAbsent(req.taskId(), id -> {
            int base = "video".equals(req.mediaType()) ? 5000 : 2500;
            long finishAt = Instant.now().toEpochMilli() + base + ThreadLocalRandom.current().nextInt(1500);
            MockTask t = new MockTask(id, req.nodeId(), req.mediaType(), finishAt, estimate, req.prompt());
            t.interrupt = req.prompt() != null && req.prompt().contains("[interrupt]");
            t.fail = req.prompt() != null && req.prompt().contains("[fail]");
            heldMp.addAndGet(estimate);
            log.info("[mock] submit task={} node={} type={} cost={}mp", id, req.nodeId(), req.mediaType(), estimate);
            return t;
        });
        return new SubmitResult(task.taskId, true);
    }

    @Override
    public Map<String, TaskStatus> status(String projectUpstreamId, Collection<String> taskIds) {
        return call("status", () -> doStatus(projectUpstreamId, taskIds));
    }

    private Map<String, TaskStatus> doStatus(String projectUpstreamId, Collection<String> taskIds) {
        Map<String, TaskStatus> result = new HashMap<>();
        long now = Instant.now().toEpochMilli();
        for (String id : taskIds) {
            MockTask task = tasks.get(id);
            if (task == null) {
                result.put(id, new TaskStatus(id, "failed", null, "上游任务不存在", 0));
                continue;
            }
            synchronized (task) {
                if (task.state != null && !"running".equals(task.state)) {
                    result.put(id, new TaskStatus(id, task.state, task.resultPath, task.message, task.costMp));
                    continue;
                }
                if (now < task.finishAt) {
                    result.put(id, new TaskStatus(id, "running", null, null, task.costMp));
                    continue;
                }
                if (task.fail) {
                    settle(task, "failed", null, "模拟失败：生成服务返回异常");
                } else if (task.interrupt) {
                    settle(task, "interrupted", null, "上游超时或服务重启，结果待核对");
                } else {
                    boolean video = "video".equals(task.mediaType);
                    String path = "assets/" + task.nodeId + "/" + task.taskId + "-0." + (video ? "gif" : "png");
                    byte[] bytes = video
                            ? MockRenderer.animation(task.prompt, task.taskId)
                            : MockRenderer.poster(task.prompt, task.taskId);
                    putFile(fileKey(projectUpstreamId, path), bytes);
                    settle(task, "succeeded", path, null);
                }
                result.put(id, new TaskStatus(id, task.state, task.resultPath, task.message, task.costMp));
            }
        }
        return result;
    }

    private void settle(MockTask task, String state, String path, String message) {
        task.state = state;
        task.resultPath = path;
        task.message = message;
        heldMp.addAndGet(-task.costMp);
        if ("succeeded".equals(state) || "interrupted".equals(state)) {
            if (!task.settled) {
                task.settled = true;
                spentMp.addAndGet(task.costMp);
            }
        }
        task.costMp = "failed".equals(state) || "cancelled".equals(state) ? 0 : task.costMp;
    }

    @Override
    public void cancel(String projectUpstreamId, String taskId) {
        run("cancel", () -> doCancel(taskId));
    }

    private void doCancel(String taskId) {
        MockTask task = tasks.get(taskId);
        if (task != null) {
            synchronized (task) {
                if (task.state == null || "running".equals(task.state)) {
                    settle(task, "cancelled", null, null);
                    task.costMp = 0;
                }
            }
        }
    }

    @Override
    public PointsSnapshot points() {
        return call("points", this::doPoints);
    }

    private PointsSnapshot doPoints() {
        long spent = spentMp.get();
        long held = Math.max(0, heldMp.get());
        long available = INITIAL_BALANCE_MP - spent - held;
        return new PointsSnapshot(INITIAL_BALANCE_MP, available, held, spent);
    }

    @Override
    public String createProject(String name, String ratio, String resolution, String styleJson) {
        return call("createProject", () -> doCreateProject(name));
    }

    private String doCreateProject(String name) {
        String id = "mock-proj-" + Ids.shortId(8).toLowerCase(Locale.ROOT);
        projects.put(id, name);
        return id;
    }

    @Override
    public void deleteProject(String upstreamId) {
        run("deleteProject", () -> doDeleteProject(upstreamId));
    }

    private void doDeleteProject(String upstreamId) {
        projects.remove(upstreamId);
        canvases.remove(upstreamId);
    }

    @Override
    public void writeCanvas(String upstreamId, String canvasJson) {
        run("writeCanvas", () -> canvases.put(upstreamId, canvasJson));
    }

    @Override
    public void textStream(TextCall call, java.util.function.Consumer<SseEvent> sink) {
        run("textStream", () -> doTextStream(call, sink));
    }

    private void doTextStream(TextCall call, java.util.function.Consumer<SseEvent> sink) {
        String base = call.prompt() == null ? "" : call.prompt().replace("[reset]", "").trim();
        String answer = "【模拟】关于「" + base + "」的画面建议：太行山的秋天，金色杨树林在晨雾中层层退远，"
                + "镜头缓慢推近，暖色调，35mm 电影质感。";
        boolean withReset = call.prompt() != null && call.prompt().contains("[reset]");
        int resetAt = answer.length() / 2;
        boolean resetSent = false;

        for (int i = 0; i < answer.length(); i += 6) {
            int end = Math.min(answer.length(), i + 6);
            if (withReset && !resetSent && i >= resetAt) {
                sink.accept(SseEvent.reset());
                resetSent = true;
            }
            sink.accept(SseEvent.text(answer.substring(i, end)));
            sleep(45);
        }
        if (withReset && !resetSent) {
            sink.accept(SseEvent.reset());
            for (int i = 0; i < answer.length(); i += 6) {
                int end = Math.min(answer.length(), i + 6);
                sink.accept(SseEvent.text(answer.substring(i, end)));
                sleep(20);
            }
        }
        sink.accept(SseEvent.done(answer));
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---------------------------------------------------------------- files

    @Override
    public byte[] readFile(String projectUpstreamId, String path) {
        return call("readFile", () -> doReadFile(projectUpstreamId, path));
    }

    private byte[] doReadFile(String projectUpstreamId, String path) {
        byte[] bytes = getFile(fileKey(projectUpstreamId, path));
        if (bytes != null) {
            return bytes;
        }
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".gif")) {
            return MockRenderer.animation("", path);
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return MockRenderer.posterJpeg("", path);
        }
        if (lower.endsWith(".png")) {
            return MockRenderer.poster("", path);
        }
        throw com.yc.studio.common.ApiException.notFound("文件");
    }

    @Override
    public void writeFile(String projectUpstreamId, String path, byte[] bytes, String contentType) {
        run("writeFile", () -> putFile(fileKey(projectUpstreamId, path), bytes));
    }

    private void putFile(String key, byte[] bytes) {
        files.put(key, bytes);
        try {
            java.nio.file.Path target = FILE_ROOT.resolve(hash(key) + ".bin");
            java.nio.file.Files.createDirectories(FILE_ROOT);
            java.nio.file.Files.write(target, bytes);
        } catch (Exception e) {
            log.warn("mock file persist failed: {}", e.getMessage());
        }
    }

    private byte[] getFile(String key) {
        byte[] memory = files.get(key);
        if (memory != null) {
            return memory;
        }
        try {
            java.nio.file.Path target = FILE_ROOT.resolve(hash(key) + ".bin");
            if (java.nio.file.Files.exists(target)) {
                byte[] bytes = java.nio.file.Files.readAllBytes(target);
                files.put(key, bytes);
                return bytes;
            }
        } catch (Exception e) {
            log.warn("mock file read failed: {}", e.getMessage());
        }
        return null;
    }

    private static String hash(String key) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(key.hashCode());
        }
    }

    private static String fileKey(String projectUpstreamId, String path) {
        return projectUpstreamId + "|" + path;
    }


    private static final class MockTask {
        private final String taskId;
        private final String nodeId;
        private final String mediaType;
        private final String prompt;
        private final long finishAt;
        private long costMp;
        private String state;
        private String resultPath;
        private String message;
        private boolean settled;
        private boolean fail;
        private boolean interrupt;

        private MockTask(String taskId, String nodeId, String mediaType, long finishAt, long costMp, String prompt) {
            this.taskId = taskId;
            this.nodeId = nodeId;
            this.mediaType = mediaType;
            this.finishAt = finishAt;
            this.costMp = costMp;
            this.prompt = prompt;
        }
    }
}
