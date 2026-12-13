package com.yc.studio.observability;

import com.yc.studio.common.ApiException;

import java.util.function.Supplier;

/**
 * 上游实现的公共留痕模板：把每个 public 方法包在 {@link #call} / {@link #run} 里，
 * 统一计时并落一条 {@code upstream_call_log}，避免每个方法重复 try/finally。
 * <p>成功记 200（HTTP 实现可用 {@link #observeStatus(int)} 上报真实状态码）；
 * 异常记 500 并带上 {@link ApiException} 的业务码，异常本身原样抛出。
 */
public abstract class UpstreamCallSupport {

    private static final int OK = 200;
    private static final int FAILED = 500;
    private static final int ERROR_CODE_MAX = 64;

    private final UpstreamCallRecorder recorder;
    /** 当前线程最近一次上游响应码，由 HTTP 实现在发送后回报。 */
    private final ThreadLocal<Integer> observedStatus = new ThreadLocal<>();
    /** 仅当处于 call/run 内部时才接收响应码，避免未留痕的调用（如健康检查）污染后续记录。 */
    private final ThreadLocal<Boolean> capturing = ThreadLocal.withInitial(() -> Boolean.FALSE);

    protected UpstreamCallSupport(UpstreamCallRecorder recorder) {
        this.recorder = recorder;
    }

    protected <T> T call(String endpoint, Supplier<T> body) {
        long startedAt = System.nanoTime();
        capturing.set(Boolean.TRUE);
        try {
            T result = body.get();
            recorder.record(endpoint, statusOrOk(), elapsedMs(startedAt), null);
            return result;
        } catch (RuntimeException e) {
            recorder.record(endpoint, FAILED, elapsedMs(startedAt), errorCode(e));
            throw e;
        } finally {
            capturing.remove();
            observedStatus.remove();
        }
    }

    protected void run(String endpoint, Runnable body) {
        call(endpoint, () -> {
            body.run();
            return null;
        });
    }

    /** HTTP 实现把真实响应码回报给最近一次 call/run；未回报时按 200 记。 */
    protected void observeStatus(int httpStatus) {
        if (Boolean.TRUE.equals(capturing.get())) {
            observedStatus.set(httpStatus);
        }
    }

    private int statusOrOk() {
        Integer value = observedStatus.get();
        return value == null ? OK : value;
    }

    private static long elapsedMs(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }

    private static String errorCode(Throwable e) {
        String code = e instanceof ApiException apiException
                ? apiException.getCode()
                : e.getClass().getSimpleName();
        return UpstreamCallRecorder.truncate(code, ERROR_CODE_MAX);
    }
}
