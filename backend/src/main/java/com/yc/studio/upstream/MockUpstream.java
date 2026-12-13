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
            MockTask t = new MockTask(id, req.nodeId(), req.mediaType(), finishAt, estimate);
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
                    String ext = "video".equals(task.mediaType) ? "mp4" : "png";
                    String path = "assets/" + task.nodeId + "/" + task.taskId + "-0." + ext;
                    if (!"video".equals(task.mediaType)) {
                        files.put(fileKey(projectUpstreamId, path), renderImage(task.taskId, "png"));
                    }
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
        byte[] bytes = files.get(fileKey(projectUpstreamId, path));
        if (bytes != null) {
            return bytes;
        }
        if (path.matches(".*\\.(png|jpg|jpeg)$")) {
            // 历史任务只存了路径，没有字节：按路径即时生成占位图，保证预览可用
            String fmt = path.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(jpg|jpeg)$") ? "jpg" : "png";
            return renderImage(path, fmt);
        }
        throw com.yc.studio.common.ApiException.notFound("文件");
    }

    @Override
    public void writeFile(String projectUpstreamId, String path, byte[] bytes, String contentType) {
        run("writeFile", () -> files.put(fileKey(projectUpstreamId, path), bytes));
    }

    private static String fileKey(String projectUpstreamId, String path) {
        return projectUpstreamId + "|" + path;
    }

    private static byte[] renderImage(String seed, String format) {
        int width = 640;
        int height = 360;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setColor(new Color(0xF3F4F6));
        g.fillRect(0, 0, width, height);
        g.setColor(new Color(0xE5E7EB));
        g.drawRect(0, 0, width - 1, height - 1);

        g.setColor(new Color(0xD1D5DB));
        g.setStroke(new java.awt.BasicStroke(2f));
        g.drawRoundRect(width / 2 - 40, height / 2 - 46, 80, 64, 12, 12);
        g.drawLine(width / 2 - 24, height / 2 - 6, width / 2 - 10, height / 2 - 22);
        g.drawLine(width / 2 - 10, height / 2 - 22, width / 2 + 6, height / 2 - 2);
        g.drawLine(width / 2 + 6, height / 2 - 2, width / 2 + 24, height / 2 - 18);

        g.setColor(new Color(0x9CA3AF));
        g.setFont(new Font("SansSerif", Font.PLAIN, 16));
        String label = "PLACEHOLDER";
        int labelWidth = g.getFontMetrics().stringWidth(label);
        g.drawString(label, (width - labelWidth) / 2, height / 2 + 42);
        String sub = tail(seed, 8);
        int subWidth = g.getFontMetrics().stringWidth(sub);
        g.setColor(new Color(0xC0C4CB));
        g.drawString(sub, (width - subWidth) / 2, height / 2 + 64);
        g.dispose();

        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, format, out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("render placeholder failed", e);
        }
    }

    private static String tail(String s, int n) {
        if (s == null) {
            return "-";
        }
        return s.length() <= n ? s : s.substring(s.length() - n);
    }

    private static final class MockTask {
        private final String taskId;
        private final String nodeId;
        private final String mediaType;
        private final long finishAt;
        private long costMp;
        private String state;
        private String resultPath;
        private String message;
        private boolean settled;
        private boolean fail;
        private boolean interrupt;

        private MockTask(String taskId, String nodeId, String mediaType, long finishAt, long costMp) {
            this.taskId = taskId;
            this.nodeId = nodeId;
            this.mediaType = mediaType;
            this.finishAt = finishAt;
            this.costMp = costMp;
        }
    }
}
