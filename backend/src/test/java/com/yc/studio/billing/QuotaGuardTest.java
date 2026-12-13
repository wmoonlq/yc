package com.yc.studio.billing;

import com.yc.studio.auth.AppUser;
import com.yc.studio.auth.UserRepository;
import com.yc.studio.common.ApiException;
import com.yc.studio.config.YcProperties;
import com.yc.studio.generation.GenerationTaskRepository;
import com.yc.studio.upstream.UpstreamPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuotaGuardTest {

    @Mock
    UserRepository users;
    @Mock
    UsageDailyRepository usage;
    @Mock
    GenerationTaskRepository tasks;
    @Mock
    UpstreamPort upstream;

    YcProperties props;
    QuotaGuard guard;

    @BeforeEach
    void setUp() {
        props = new YcProperties();
        props.getQuota().setPlatformFloorMp(50_000_000L);
        props.getConcurrency().setPerUserImage(1);
        props.getConcurrency().setGlobalImage(2);
        guard = new QuotaGuard(users, usage, tasks, upstream, props);
    }

    private AppUser user(Long dailyQuota, Long monthlyQuota) {
        AppUser u = new AppUser();
        u.setId(1L);
        u.setUsername("u");
        u.setStatus("ACTIVE");
        u.setDailyQuotaMp(dailyQuota);
        u.setMonthlyQuotaMp(monthlyQuota);
        return u;
    }

    @Test
    void blocksEveryoneWhenPlatformBalanceIsLow() {
        when(users.findById(1L)).thenReturn(Optional.of(user(10_000_000L, 100_000_000L)));
        when(upstream.points()).thenReturn(new UpstreamPort.PointsSnapshot(50_000_000L, 50_000_001L, 0, 0));

        assertThatThrownBy(() -> guard.check(1L, "image", 5_000_000L))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("PLATFORM_LOW_BALANCE"));
    }

    @Test
    void blocksUserWhenDailyQuotaExceeded() {
        when(users.findById(1L)).thenReturn(Optional.of(user(1_000_000L, 100_000_000L)));
        when(upstream.points()).thenReturn(new UpstreamPort.PointsSnapshot(10_000_000_000L, 9_000_000_000L, 0, 0));
        when(usage.sumSpent(eq(1L), any(LocalDate.class), any(LocalDate.class))).thenReturn(900_000L);

        assertThatThrownBy(() -> guard.check(1L, "image", 320_000L))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("USER_QUOTA_EXCEEDED"));
    }

    @Test
    void blocksWhenUserHasInflightTask() {
        when(users.findById(1L)).thenReturn(Optional.of(user(10_000_000L, 100_000_000L)));
        when(upstream.points()).thenReturn(new UpstreamPort.PointsSnapshot(10_000_000_000L, 9_000_000_000L, 0, 0));
        when(usage.sumSpent(eq(1L), any(LocalDate.class), any(LocalDate.class))).thenReturn(0L);
        when(tasks.countByOwnerIdAndStateIn(eq(1L), anyCollection())).thenReturn(1L);

        assertThatThrownBy(() -> guard.check(1L, "image", 320_000L))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("TOO_MANY_INFLIGHT"));
    }

    @Test
    void allowsWhenAllGatesPass() {
        when(users.findById(1L)).thenReturn(Optional.of(user(10_000_000L, 100_000_000L)));
        when(upstream.points()).thenReturn(new UpstreamPort.PointsSnapshot(10_000_000_000L, 9_000_000_000L, 0, 0));
        when(usage.sumSpent(eq(1L), any(LocalDate.class), any(LocalDate.class))).thenReturn(0L);
        when(tasks.countByOwnerIdAndStateIn(eq(1L), anyCollection())).thenReturn(0L);
        when(tasks.countByStateIn(anyCollection())).thenReturn(0L);

        guard.check(1L, "image", 320_000L);
    }
}
