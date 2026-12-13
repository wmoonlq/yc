package com.yc.studio.upstream;

import com.yc.studio.observability.UpstreamCallRecorder;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MockTextStreamTest {

    private final MockUpstream upstream = new MockUpstream(mock(UpstreamCallRecorder.class));

    private List<SseEvent> collect(String prompt) {
        List<SseEvent> events = new ArrayList<>();
        upstream.textStream(new UpstreamPort.TextCall(
                "req-1", "proj-1", "provider_volc_ark", "deepseek-v4-1-flash-261017",
                prompt, "system", List.of()), events::add);
        return events;
    }

    @Test
    void emitsTextThenDone() {
        List<SseEvent> events = collect("长治的秋天");

        assertThat(events).isNotEmpty();
        assertThat(events.get(0).type()).isEqualTo("text");
        assertThat(events.get(events.size() - 1).type()).isEqualTo("done");
        assertThat(events.stream().noneMatch(e -> "reset".equals(e.type()))).isTrue();

        String joined = events.stream()
                .filter(e -> "text".equals(e.type()))
                .map(SseEvent::delta)
                .reduce("", String::concat);
        assertThat(joined).isEqualTo(events.get(events.size() - 1).answer());
    }

    @Test
    void resetClearsAndReplaysWhenRequested() {
        List<SseEvent> events = collect("长治的秋天 [reset]");

        int resetIndex = -1;
        for (int i = 0; i < events.size(); i++) {
            if ("reset".equals(events.get(i).type())) {
                resetIndex = i;
                break;
            }
        }
        assertThat(resetIndex).isGreaterThan(0);

        // reset 之后必须还有内容，且最终 done 携带完整答案
        assertThat(events.subList(resetIndex + 1, events.size()))
                .anyMatch(e -> "text".equals(e.type()));
        assertThat(events.get(events.size() - 1).type()).isEqualTo("done");
    }
}
