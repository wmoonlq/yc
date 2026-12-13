package com.yc.studio;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 文本流端到端：POST → SSE 事件序列 → 落库状态。 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:textflow;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "yc.auth.allow-register=true"
        })
class TextStreamFlowTest {

    @Autowired
    TestRestTemplate rest;

    private HttpHeaders headers(String cookie) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.setAccept(java.util.List.of(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON));
        if (cookie != null) {
            h.add(HttpHeaders.COOKIE, cookie);
        }
        return h;
    }

    private String login(String username, String password) {
        ResponseEntity<JsonNode> res = rest.exchange("/api/auth/login", HttpMethod.POST,
                new HttpEntity<>(Map.of("username", username, "password", password),
                        new HttpHeaders() {{ setContentType(MediaType.APPLICATION_JSON); }}),
                JsonNode.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        String setCookie = res.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    @Test
    void streamsTextAndHandlesReset() {
        String cookie = login("admin", "admin123");

        ResponseEntity<JsonNode> project = rest.exchange("/api/projects", HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "text-project", "ratio", "16:9", "resolution", "720p"),
                        new HttpHeaders() {{ setContentType(MediaType.APPLICATION_JSON); add(HttpHeaders.COOKIE, cookie); }}),
                JsonNode.class);
        String publicId = project.getBody().get("publicId").asText();

        Map<String, Object> body = Map.of(
                "providerId", "provider_volc_ark",
                "modelId", "deepseek-v4-1-flash-261017",
                "prompt", "长治的秋天 [reset]",
                "systemPrompt", "你是一名广告导演。",
                "history", java.util.List.of());

        ResponseEntity<String> res = rest.exchange("/api/projects/" + publicId + "/text/stream",
                HttpMethod.POST, new HttpEntity<>(body, headers(cookie)), String.class);

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        String stream = res.getBody();
        assertThat(stream).isNotNull();
        assertThat(stream).contains("\"type\":\"text\"");
        assertThat(stream).contains("\"type\":\"reset\"");
        assertThat(stream).contains("\"type\":\"done\"");
        assertThat(stream).contains("\"requestId\":\"");
    }

    @Test
    void rejectsUnknownModel() {
        String cookie = login("admin", "admin123");
        ResponseEntity<JsonNode> project = rest.exchange("/api/projects", HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "text-bad", "ratio", "16:9", "resolution", "720p"),
                        new HttpHeaders() {{ setContentType(MediaType.APPLICATION_JSON); add(HttpHeaders.COOKIE, cookie); }}),
                JsonNode.class);
        String publicId = project.getBody().get("publicId").asText();

        Map<String, Object> body = Map.of(
                "providerId", "nope", "modelId", "nope", "prompt", "hi", "history", java.util.List.of());

        ResponseEntity<JsonNode> res = rest.exchange("/api/projects/" + publicId + "/text/stream",
                HttpMethod.POST, new HttpEntity<>(body, headers(cookie)), JsonNode.class);

        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(res.getBody().get("code").asText()).isEqualTo("MODEL_NOT_FOUND");
    }
}
