package com.yc.studio;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端：注册 → 登录 → 建项目 → 建节点 → 提交 → 轮询 → 记账，以及两条关键不变量。
 * 使用内存库与 mock 上游，不影响本机正在运行的实例。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:mvp;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "yc.auth.allow-register=true"
        })
class MvpFlowTest {

    @Autowired
    TestRestTemplate rest;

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
    void fullFlowAndInvariants() throws Exception {
        register("alice", "alice123");
        register("bob", "bob1234");
        String alice = login("alice", "alice123");
        String bob = login("bob", "bob1234");

        // 1) alice 建项目
        ResponseEntity<JsonNode> created = post("/api/projects",
                Map.of("name", "alice-project", "ratio", "16:9", "resolution", "720p"), alice);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String publicId = created.getBody().get("publicId").asText();

        // 2) bob 越权访问：必须 404，而不是 403（不泄漏资源存在性）
        ResponseEntity<JsonNode> forbidden = get("/api/projects/" + publicId + "/canvas", bob);
        assertThat(forbidden.getStatusCode().value()).isEqualTo(404);

        // 3) alice 建图片节点
        ResponseEntity<JsonNode> nodeRes = post("/api/projects/" + publicId + "/canvas/nodes",
                Map.of("type", "image"), alice);
        assertThat(nodeRes.getStatusCode().value()).isEqualTo(201);
        String nodeId = nodeRes.getBody().get("nodeId").asText();

        Map<String, Object> genBody = Map.of(
                "nodeId", nodeId,
                "mediaType", "image",
                "providerId", "provider_volc_ark",
                "modelId", "doubao-seedream-5-0-flash-260915",
                "prompt", "autumn mountains",
                "size", "1K",
                "ratio", "16:9",
                "confirmed", true);

        // 4) 提交成功
        ResponseEntity<JsonNode> submitted = post("/api/projects/" + publicId + "/generations", genBody, alice);
        assertThat(submitted.getStatusCode().value()).isEqualTo(202);
        String taskId = submitted.getBody().get("taskId").asText();

        // 5) 同节点立即重复提交：409 NODE_BUSY
        ResponseEntity<JsonNode> duplicate = post("/api/projects/" + publicId + "/generations", genBody, alice);
        assertThat(duplicate.getStatusCode().value()).isEqualTo(409);
        assertThat(duplicate.getBody().get("code").asText()).isEqualTo("NODE_BUSY");

        // 6) 视频时长 7 秒未确认：400 DURATION_NOT_ALLOWED，且给出归一化时长 8
        ResponseEntity<JsonNode> videoNode = post("/api/projects/" + publicId + "/canvas/nodes",
                Map.of("type", "video"), alice);
        String vidNodeId = videoNode.getBody().get("nodeId").asText();
        Map<String, Object> videoBody = new java.util.LinkedHashMap<>();
        videoBody.put("nodeId", vidNodeId);
        videoBody.put("mediaType", "video");
        videoBody.put("providerId", "provider_f3cde494d02f44d85f9c49249f0c9669");
        videoBody.put("modelId", "seedance-2-0-mini");
        videoBody.put("prompt", "slow push in");
        videoBody.put("resolution", "480p");
        videoBody.put("ratio", "16:9");
        videoBody.put("duration", 7);
        videoBody.put("mode", "text");
        videoBody.put("confirmed", true);
        videoBody.put("confirmedDuration", false);
        ResponseEntity<JsonNode> badDuration = post("/api/projects/" + publicId + "/generations", videoBody, alice);
        assertThat(badDuration.getStatusCode().value()).isEqualTo(400);
        assertThat(badDuration.getBody().get("code").asText()).isEqualTo("DURATION_NOT_ALLOWED");
        assertThat(badDuration.getBody().get("detail").get("normalizedDuration").asInt()).isEqualTo(8);

        // 7) 轮询直到图片任务成功
        String state = null;
        JsonNode finalTask = null;
        long deadline = System.currentTimeMillis() + 25_000;
        while (System.currentTimeMillis() < deadline) {
            ResponseEntity<JsonNode> page = get("/api/generations?page=1&pageSize=10", alice);
            for (JsonNode item : page.getBody().get("items")) {
                if (taskId.equals(item.get("taskId").asText())) {
                    finalTask = item;
                    state = item.get("state").asText();
                }
            }
            if ("SUCCEEDED".equals(state)) {
                break;
            }
            Thread.sleep(400);
        }
        assertThat(state).isEqualTo("SUCCEEDED");
        assertThat(finalTask.get("resultPath").asText()).startsWith("assets/" + nodeId + "/");
        assertThat(finalTask.get("costMp").asText()).isEqualTo("320000");

        // 8) 本地记账：个人用量增加，平台余额相应减少
        ResponseEntity<JsonNode> usage = get("/api/usage/me", alice);
        assertThat(usage.getBody().get("spentMp").asText()).isEqualTo("320000");
        assertThat(usage.getBody().get("taskCount").asInt()).isGreaterThanOrEqualTo(1);

        ResponseEntity<JsonNode> bobUsage = get("/api/usage/me", bob);
        assertThat(bobUsage.getBody().get("spentMp").asText()).isEqualTo("0");

        // 9) 节点在任务完成后释放，可再次提交
        ResponseEntity<JsonNode> again = post("/api/projects/" + publicId + "/generations", genBody, alice);
        assertThat(again.getStatusCode().value()).isEqualTo(202);
    }

    @Test
    void unauthenticatedRequestIsRejected() {
        ResponseEntity<JsonNode> res = get("/api/projects", null);
        assertThat(res.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void adminCanListUsers() {
        String admin = login("admin", "admin123");
        ResponseEntity<JsonNode> users = get("/api/admin/users", admin);
        assertThat(users.getStatusCode().value()).isEqualTo(200);
        assertThat(users.getBody().isArray()).isTrue();
        List<String> names = users.getBody().findValuesAsText("username");
        assertThat(names).contains("admin");
    }
}
