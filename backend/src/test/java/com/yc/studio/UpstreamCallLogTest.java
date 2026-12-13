package com.yc.studio;

import com.fasterxml.jackson.databind.JsonNode;
import com.yc.studio.observability.UpstreamCallLog;
import com.yc.studio.observability.UpstreamCallLogCleaner;
import com.yc.studio.observability.UpstreamCallLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上游留痕端到端：一次生成必须落一条 endpoint=generate/httpStatus=200 的记录，
 * 且该记录只能由管理员通过 /api/admin/calls 读取。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:calllog;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "yc.auth.allow-register=true"
        })
class UpstreamCallLogTest {

    @Autowired
    TestRestTemplate rest;

    @Autowired
    UpstreamCallLogRepository callLogs;

    @Autowired
    UpstreamCallLogCleaner cleaner;

    private HttpHeaders headers(String cookie) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (cookie != null) {
            h.add(HttpHeaders.COOKIE, cookie);
        }
        return h;
    }

    private ResponseEntity<JsonNode> post(String path, Object body, String cookie) {
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers(cookie)), JsonNode.class);
    }

    private ResponseEntity<JsonNode> get(String path, String cookie) {
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(cookie)), JsonNode.class);
    }

    private void register(String username, String password) {
        ResponseEntity<JsonNode> res = post("/api/auth/register",
                Map.of("username", username, "password", password, "displayName", username), null);
        assertThat(res.getStatusCode().value()).isEqualTo(201);
    }

    private String login(String username, String password) {
        ResponseEntity<JsonNode> res = post("/api/auth/login",
                Map.of("username", username, "password", password), null);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        String setCookie = res.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotNull();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    @Test
    void generateCallIsRecordedAndVisibleToAdmin() throws Exception {
        String admin = login("admin", "admin123");

        ResponseEntity<JsonNode> created = post("/api/projects",
                Map.of("name", "obs-project", "ratio", "16:9", "resolution", "720p"), admin);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String publicId = created.getBody().get("publicId").asText();

        ResponseEntity<JsonNode> nodeRes = post("/api/projects/" + publicId + "/canvas/nodes",
                Map.of("type", "image"), admin);
        assertThat(nodeRes.getStatusCode().value()).isEqualTo(201);
        String nodeId = nodeRes.getBody().get("nodeId").asText();

        Map<String, Object> genBody = Map.of(
                "nodeId", nodeId,
                "mediaType", "image",
                "providerId", "provider_volc_ark",
                "modelId", "doubao-seedream-5-0-flash-260915",
                "prompt", "observability",
                "size", "1K",
                "ratio", "16:9",
                "confirmed", true);
        ResponseEntity<JsonNode> submitted = post("/api/projects/" + publicId + "/generations", genBody, admin);
        assertThat(submitted.getStatusCode().value()).isEqualTo(202);
        String taskId = submitted.getBody().get("taskId").asText();

        waitForTaskSucceeded(admin, taskId);

        ResponseEntity<JsonNode> calls = get("/api/admin/calls?limit=100", admin);
        assertThat(calls.getStatusCode().value()).isEqualTo(200);
        assertThat(calls.getBody().isArray()).isTrue();

        JsonNode generateCall = null;
        for (JsonNode item : calls.getBody()) {
            if ("generate".equals(item.get("endpoint").asText())) {
                generateCall = item;
            }
        }
        assertThat(generateCall).isNotNull();
        assertThat(generateCall.get("httpStatus").asInt()).isEqualTo(200);
        assertThat(generateCall.get("durationMs").asInt()).isGreaterThanOrEqualTo(0);
        assertThat(generateCall.has("errorCode")).isTrue();
        assertThat(generateCall.get("traceId").asText()).isNotBlank();
        assertThat(generateCall.get("createdAt").asText()).isNotBlank();
    }

    @Test
    void normalUserCannotReadCallLog() {
        register("observer", "observer123");
        String user = login("observer", "observer123");

        ResponseEntity<JsonNode> calls = get("/api/admin/calls", user);

        assertThat(calls.getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void cleanupPurgesRowsOlderThanRetentionWindow() {
        callLogs.save(row("expired-endpoint", LocalDateTime.now().minusDays(31)));
        callLogs.save(row("fresh-endpoint", LocalDateTime.now()));

        cleaner.purgeExpired();

        assertThat(callLogs.findAll())
                .extracting(UpstreamCallLog::getEndpoint)
                .contains("fresh-endpoint")
                .doesNotContain("expired-endpoint");
    }

    private UpstreamCallLog row(String endpoint, LocalDateTime createdAt) {
        UpstreamCallLog row = new UpstreamCallLog();
        row.setEndpoint(endpoint);
        row.setHttpStatus(200);
        row.setDurationMs(1);
        row.setCreatedAt(createdAt);
        return row;
    }

    private void waitForTaskSucceeded(String cookie, String taskId) throws InterruptedException {
        String state = null;
        long deadline = System.currentTimeMillis() + 25_000;
        while (System.currentTimeMillis() < deadline) {
            ResponseEntity<JsonNode> page = get("/api/generations?page=1&pageSize=10", cookie);
            for (JsonNode item : page.getBody().get("items")) {
                if (taskId.equals(item.get("taskId").asText())) {
                    state = item.get("state").asText();
                }
            }
            if ("SUCCEEDED".equals(state)) {
                return;
            }
            Thread.sleep(400);
        }
        throw new AssertionError("task did not finish within 25s: taskId=" + taskId + " state=" + state);
    }
}
