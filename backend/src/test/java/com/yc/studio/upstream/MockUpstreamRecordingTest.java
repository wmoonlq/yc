package com.yc.studio.upstream;

import com.yc.studio.common.ApiException;
import com.yc.studio.observability.UpstreamCallRecorder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 确认 Mock 上游的每个公开方法都按约定端点名留痕，便于按 traceId 排查。 */
class MockUpstreamRecordingTest {

    private final UpstreamCallRecorder recorder = mock(UpstreamCallRecorder.class);
    private final MockUpstream upstream = new MockUpstream(recorder);

    @Test
    void eachPublicMethodIsRecordedWithItsEndpoint() {
        upstream.models();
        upstream.price(new UpstreamPort.PriceReq("proj-1", "image", "provider_volc_ark",
                "doubao-seedream-5-0-flash-260915", "1K", null, "16:9", null));
        upstream.generate(new UpstreamPort.GenRequest("task-1", "img-node-1", "proj-1", "assets/img-node-1",
                "image", "provider_volc_ark", "doubao-seedream-5-0-flash-260915", "autumn",
                "1K", "16:9", null, null, null, null));
        upstream.status("proj-1", List.of("task-1"));
        upstream.cancel("proj-1", "task-1");
        upstream.points();
        upstream.createProject("proj", "16:9", "720p", "{}");
        upstream.writeCanvas("proj-1", "{}");
        upstream.deleteProject("proj-1");
        upstream.writeFile("proj-1", "uploads/a.bin", new byte[]{1}, "application/octet-stream");
        upstream.readFile("proj-1", "uploads/a.bin");
        upstream.textStream(new UpstreamPort.TextCall("req-1", "proj-1", "provider_volc_ark",
                "deepseek-v4-1-flash-261017", "hi", null, List.of()), event -> {
        });

        for (String endpoint : List.of("models", "price", "generate", "status", "cancel", "points",
                "createProject", "writeCanvas", "deleteProject", "writeFile", "readFile", "textStream")) {
            verify(recorder).record(eq(endpoint), eq(200), anyLong(), isNull());
        }
    }

    @Test
    void failureIsRecordedAs500WithApiErrorCode() {
        assertThatThrownBy(() -> upstream.readFile("proj-1", "assets/missing.mp4"))
                .isInstanceOf(ApiException.class);

        verify(recorder).record(eq("readFile"), eq(500), anyLong(), eq("RESOURCE_NOT_FOUND"));
    }
}
