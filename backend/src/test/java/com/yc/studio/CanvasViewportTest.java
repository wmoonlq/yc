package com.yc.studio;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 画布坐标与视口：拖动持久化、缩放夹取、刷新后可恢复。 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:canvasflow;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "yc.auth.allow-register=true"
        })
class CanvasViewportTest {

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

    private String login() {
        ResponseEntity<JsonNode> res = rest.exchange("/api/auth/login", HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "admin", "password", "admin123"), headers(null)), JsonNode.class);
        String cookie = res.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        return cookie.substring(0, cookie.indexOf(';'));
    }

    private String project(String cookie) {
        ResponseEntity<JsonNode> res = rest.exchange("/api/projects", HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "canvas-project", "ratio", "16:9", "resolution", "720p"),
                        headers(cookie)), JsonNode.class);
        return res.getBody().get("publicId").asText();
    }

    @Test
    void nodePositionAndViewportPersist() {
        String cookie = login();
        String projectId = project(cookie);

        ResponseEntity<JsonNode> node = rest.exchange("/api/projects/" + projectId + "/canvas/nodes",
                HttpMethod.POST, new HttpEntity<>(Map.of("type", "image"), headers(cookie)), JsonNode.class);
        String nodeId = node.getBody().get("nodeId").asText();

        ResponseEntity<Void> moved = rest.exchange(
                "/api/projects/" + projectId + "/canvas/nodes/" + nodeId,
                HttpMethod.PUT, new HttpEntity<>(Map.of("x", 500, "y", 300), headers(cookie)), Void.class);
        assertThat(moved.getStatusCode().value()).isEqualTo(204);

        ResponseEntity<JsonNode> viewport = rest.exchange(
                "/api/projects/" + projectId + "/canvas/viewport",
                HttpMethod.PUT, new HttpEntity<>(Map.of("x", 120, "y", 80, "zoom", 1.5), headers(cookie)),
                JsonNode.class);
        assertThat(viewport.getStatusCode().value()).isEqualTo(200);
        assertThat(viewport.getBody().get("zoom").asDouble()).isEqualTo(1.5);

        ResponseEntity<JsonNode> canvas = rest.exchange("/api/projects/" + projectId + "/canvas",
                HttpMethod.GET, new HttpEntity<>(headers(cookie)), JsonNode.class);
        JsonNode first = canvas.getBody().get("nodes").get(0);
        assertThat(first.get("x").asInt()).isEqualTo(500);
        assertThat(first.get("y").asInt()).isEqualTo(300);
        assertThat(canvas.getBody().get("viewport").get("x").asDouble()).isEqualTo(120);
        assertThat(canvas.getBody().get("viewport").get("zoom").asDouble()).isEqualTo(1.5);
    }

    @Test
    void viewportZoomIsClamped() {
        String cookie = login();
        String projectId = project(cookie);

        ResponseEntity<JsonNode> tooBig = rest.exchange(
                "/api/projects/" + projectId + "/canvas/viewport",
                HttpMethod.PUT, new HttpEntity<>(Map.of("x", 0, "y", 0, "zoom", 9.0), headers(cookie)),
                JsonNode.class);
        assertThat(tooBig.getBody().get("zoom").asDouble()).isEqualTo(3.0);

        ResponseEntity<JsonNode> tooSmall = rest.exchange(
                "/api/projects/" + projectId + "/canvas/viewport",
                HttpMethod.PUT, new HttpEntity<>(Map.of("x", 0, "y", 0, "zoom", 0.01), headers(cookie)),
                JsonNode.class);
        assertThat(tooSmall.getBody().get("zoom").asDouble()).isEqualTo(0.2);
    }

    @Test
    void moveRejectsForeignProject() {
        String adminCookie = login();
        String projectId = project(adminCookie);

        ResponseEntity<JsonNode> reg = rest.exchange("/api/auth/register", HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "canvasuser", "password", "canvas123"), headers(null)),
                JsonNode.class);
        assertThat(reg.getStatusCode().value()).isEqualTo(201);

        ResponseEntity<JsonNode> loginRes = rest.exchange("/api/auth/login", HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "canvasuser", "password", "canvas123"), headers(null)),
                JsonNode.class);
        String other = loginRes.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        other = other.substring(0, other.indexOf(';'));

        ResponseEntity<JsonNode> res = rest.exchange(
                "/api/projects/" + projectId + "/canvas/nodes/img-node-1",
                HttpMethod.PUT, new HttpEntity<>(Map.of("x", 1, "y", 1), headers(other)), JsonNode.class);
        assertThat(res.getStatusCode().value()).isEqualTo(404);
    }
}
