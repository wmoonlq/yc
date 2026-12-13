package com.yc.studio.upstream;

/** 上游文本流的四种事件（对应 API 文档 C-19）。 */
public record SseEvent(String type, String delta, String answer, String notice) {

    public static SseEvent text(String delta) {
        return new SseEvent("text", delta, null, null);
    }

    public static SseEvent reset() {
        return new SseEvent("reset", null, null, null);
    }

    public static SseEvent done(String answer) {
        return new SseEvent("done", null, answer, null);
    }

    public static SseEvent error(String notice) {
        return new SseEvent("error", null, null, notice);
    }
}
