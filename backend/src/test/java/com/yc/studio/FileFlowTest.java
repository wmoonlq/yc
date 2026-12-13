package com.yc.studio;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 参考图上传 → 下载回读；路径越权校验。 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:fileflow;MODE=MySQL;DB_CLOSE_DELAY=-1",
                "yc.auth.allow-register=true"
        })
class FileFlowTest {

    @Autowired
    TestRestTemplate rest;

    private HttpHeaders json(String cookie) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (cookie != null) {
            h.add(HttpHeaders.COOKIE, cookie);
        }
        return h;
    }

    private String login() {
        ResponseEntity<JsonNode> res = rest.exchange("/api/auth/login", HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "admin", "password", "admin123"), json(null)), JsonNode.class);
        String setCookie = res.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    private String project(String cookie) {
        ResponseEntity<JsonNode> res = rest.exchange("/api/projects", HttpMethod.POST,
                new HttpEntity<>(Map.of("name", "file-project", "ratio", "16:9", "resolution", "720p"), json(cookie)),
                JsonNode.class);
        return res.getBody().get("publicId").asText();
    }

    @Test
    void uploadThenDownloadRoundTrip() {
        String cookie = login();
        String projectId = project(cookie);

        byte[] payload = new byte[]{1, 2, 3, 4, 5, 6};
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(payload) {
            @Override
            public String getFilename() {
                return "ref.png";
            }
        });
        HttpHeaders uploadHeaders = new HttpHeaders();
        uploadHeaders.setContentType(MediaType.MULTIPART_FORM_DATA);
        uploadHeaders.add(HttpHeaders.COOKIE, cookie);

        ResponseEntity<JsonNode> uploaded = rest.exchange("/api/projects/" + projectId + "/files",
                HttpMethod.POST, new HttpEntity<>(form, uploadHeaders), JsonNode.class);

        assertThat(uploaded.getStatusCode().value()).isEqualTo(201);
        String path = uploaded.getBody().get("path").asText();
        assertThat(path).startsWith("uploads/").endsWith(".png");
        assertThat(uploaded.getBody().get("sizeBytes").asLong()).isEqualTo(payload.length);

        ResponseEntity<byte[]> downloaded = rest.exchange(
                "/api/projects/" + projectId + "/files/download?path={p}",
                HttpMethod.GET, new HttpEntity<>(json(cookie)), byte[].class, path);

        assertThat(downloaded.getStatusCode().value()).isEqualTo(200);
        assertThat(downloaded.getBody()).isEqualTo(payload);
        assertThat(downloaded.getHeaders().getContentType().toString()).contains("image/png");
    }

    @Test
    void downloadRejectsTraversalPath() {
        String cookie = login();
        String projectId = project(cookie);

        ResponseEntity<JsonNode> res = rest.exchange(
                "/api/projects/" + projectId + "/files/download?path={p}",
                HttpMethod.GET, new HttpEntity<>(json(cookie)), JsonNode.class, "../etc/passwd");

        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(res.getBody().get("code").asText()).isEqualTo("INVALID_PATH");
    }

    @Test
    void downloadRequiresOwnership() {
        String adminCookie = login();
        String projectId = project(adminCookie);

        ResponseEntity<JsonNode> register = rest.exchange("/api/auth/register", HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "fileuser", "password", "file1234"), json(null)), JsonNode.class);
        assertThat(register.getStatusCode().value()).isEqualTo(201);

        ResponseEntity<JsonNode> loginRes = rest.exchange("/api/auth/login", HttpMethod.POST,
                new HttpEntity<>(Map.of("username", "fileuser", "password", "file1234"), json(null)), JsonNode.class);
        String otherCookie = loginRes.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        otherCookie = otherCookie.substring(0, otherCookie.indexOf(';'));

        ResponseEntity<JsonNode> res = rest.exchange(
                "/api/projects/" + projectId + "/files/download?path={p}",
                HttpMethod.GET, new HttpEntity<>(json(otherCookie)), JsonNode.class, "uploads/a.png");

        assertThat(res.getStatusCode().value()).isEqualTo(404);
    }
}
