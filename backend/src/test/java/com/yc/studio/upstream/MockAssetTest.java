package com.yc.studio.upstream;

import com.yc.studio.common.ApiException;
import com.yc.studio.observability.UpstreamCallRecorder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class MockAssetTest {

    private final MockUpstream upstream = new MockUpstream(mock(UpstreamCallRecorder.class));

    @Test
    void writeThenReadReturnsSameBytes() {
        byte[] payload = new byte[]{1, 2, 3, 4};
        upstream.writeFile("proj-1", "uploads/a.bin", payload, "application/octet-stream");
        assertThat(upstream.readFile("proj-1", "uploads/a.bin")).isEqualTo(payload);
    }

    @Test
    void generatedPlaceholderIsRealPng() {
        byte[] png = upstream.readFile("proj-1", "assets/img-node-1/task-0.png");
        assertThat(png.length).isGreaterThan(1000);
        // PNG magic number
        assertThat(png[0] & 0xFF).isEqualTo(0x89);
        assertThat(png[1] & 0xFF).isEqualTo(0x50);
        assertThat(png[2] & 0xFF).isEqualTo(0x4E);
        assertThat(png[3] & 0xFF).isEqualTo(0x47);
    }

    @Test
    void generatedPlaceholderIsRealJpegForJpgPath() {
        byte[] jpg = upstream.readFile("proj-1", "assets/img-node-1/task-0.jpg");
        assertThat(jpg.length).isGreaterThan(1000);
        // JPEG magic number
        assertThat(jpg[0] & 0xFF).isEqualTo(0xFF);
        assertThat(jpg[1] & 0xFF).isEqualTo(0xD8);
    }

    @Test
    void generatedAnimationIsGif() {
        byte[] gif = upstream.readFile("proj-1", "assets/vid-node-1/task-0.gif");
        assertThat(gif.length).isGreaterThan(1000);
        assertThat(new String(gif, 0, 6, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("GIF89a");
    }

    @Test
    void unknownBinaryPathIsNotFound() {
        assertThatThrownBy(() -> upstream.readFile("proj-1", "assets/x.mp4"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void filesAreScopedByProject() {
        byte[] payload = new byte[]{9, 9};
        upstream.writeFile("proj-a", "uploads/a.bin", payload, "application/octet-stream");
        assertThatThrownBy(() -> upstream.readFile("proj-b", "uploads/a.bin"))
                .isInstanceOf(ApiException.class);
    }
}
