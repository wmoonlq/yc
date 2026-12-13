package com.yc.studio.observability;

import com.yc.studio.common.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDateTime;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UpstreamCallRecorderTest {

    private final UpstreamCallLogRepository repository = mock(UpstreamCallLogRepository.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final UpstreamCallRecorder recorder = newRecorder();

    private UpstreamCallRecorder newRecorder() {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus(true));
        return new UpstreamCallRecorder(repository, txManager);
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void recordPersistsRowWithTraceIdAndFields() {
        MDC.put("traceId", "trace-abc");

        recorder.record("generate", 200, 42, null);

        ArgumentCaptor<UpstreamCallLog> captor = ArgumentCaptor.forClass(UpstreamCallLog.class);
        verify(repository).save(captor.capture());
        UpstreamCallLog row = captor.getValue();
        assertThat(row.getTraceId()).isEqualTo("trace-abc");
        assertThat(row.getEndpoint()).isEqualTo("generate");
        assertThat(row.getHttpStatus()).isEqualTo(200);
        assertThat(row.getDurationMs()).isEqualTo(42);
        assertThat(row.getErrorCode()).isNull();
        assertThat(row.getCreatedAt()).isNotNull();
        verify(txManager).commit(any());
    }

    @Test
    void recordTruncatesOversizedFieldsAndClampsNegativeDuration() {
        MDC.put("traceId", "x".repeat(80));

        recorder.record("status", 500, -5, "E".repeat(80));

        ArgumentCaptor<UpstreamCallLog> captor = ArgumentCaptor.forClass(UpstreamCallLog.class);
        verify(repository).save(captor.capture());
        UpstreamCallLog row = captor.getValue();
        assertThat(row.getTraceId()).hasSize(32);
        assertThat(row.getErrorCode()).hasSize(64);
        assertThat(row.getDurationMs()).isZero();
    }

    @Test
    void databaseFailureNeverBreaksUpstreamCall() {
        when(repository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThatCode(() -> recorder.record("generate", 200, 1, null))
                .doesNotThrowAnyException();

        verify(txManager).rollback(any());
    }

    @Test
    void supportRecordsSuccessWithRealStatusAndFailureWithApiCode() {
        UpstreamCallRecorder calls = mock(UpstreamCallRecorder.class);
        TestSupport support = new TestSupport(calls);

        assertThat(support.call("models", () -> "ok")).isEqualTo("ok");
        verify(calls).record(eq("models"), eq(200), anyLong(), isNull());

        assertThat(support.callWithStatus("readFile", 206, () -> "bytes")).isEqualTo("bytes");
        verify(calls).record(eq("readFile"), eq(206), anyLong(), isNull());

        support.run("cancel", () -> {
        });
        verify(calls).record(eq("cancel"), eq(200), anyLong(), isNull());

        ApiException failure = ApiException.upstream("UPSTREAM_ERROR", "boom");
        assertThatThrownBy(() -> support.call("generate", () -> {
            throw failure;
        })).isSameAs(failure);
        verify(calls).record(eq("generate"), eq(500), anyLong(), eq("UPSTREAM_ERROR"));
    }

    @Test
    void supportUsesExceptionTypeWhenNoApiCode() {
        UpstreamCallRecorder calls = mock(UpstreamCallRecorder.class);
        TestSupport support = new TestSupport(calls);

        assertThatThrownBy(() -> support.call("status", () -> {
            throw new IllegalStateException("x");
        })).isInstanceOf(IllegalStateException.class);

        verify(calls).record(eq("status"), eq(500), anyLong(), eq("IllegalStateException"));
    }

    @Test
    void cleanerDeletesOnlyWhenExpiredRowsExist() {
        UpstreamCallLogRepository logs = mock(UpstreamCallLogRepository.class);
        when(logs.countByCreatedAtBefore(any())).thenReturn(0L);
        UpstreamCallLogCleaner cleaner = new UpstreamCallLogCleaner(logs);

        cleaner.purgeExpired();
        verify(logs, never()).deleteOlderThan(any());

        when(logs.countByCreatedAtBefore(any())).thenReturn(3L);
        when(logs.deleteOlderThan(any())).thenReturn(3);
        cleaner.purgeExpired();

        ArgumentCaptor<LocalDateTime> threshold = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(logs).deleteOlderThan(threshold.capture());
        assertThat(threshold.getValue()).isBefore(LocalDateTime.now().minusDays(29));
    }

    private static final class TestSupport extends UpstreamCallSupport {

        private TestSupport(UpstreamCallRecorder recorder) {
            super(recorder);
        }

        private <T> T callWithStatus(String endpoint, int status, Supplier<T> body) {
            return call(endpoint, () -> {
                observeStatus(status);
                return body.get();
            });
        }
    }
}
