package com.yc.studio.billing;

import com.yc.studio.auth.AppUser;
import com.yc.studio.auth.UserRepository;
import com.yc.studio.common.ApiException;
import com.yc.studio.config.YcProperties;
import com.yc.studio.generation.GenerationTaskRepository;
import com.yc.studio.upstream.UpstreamPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 三层闸门：用户配额（本地账） → 平台余额（上游账） → 并发信号量。
 * 两层账各司其职，不混用：本地账能按人拆，上游账才是全局真相。
 */
@Service
@RequiredArgsConstructor
public class QuotaGuard {

    private static final List<String> ACTIVE_STATES =
            List.of("SUBMITTING", "SUBMIT_UNKNOWN", "RUNNING");

    private final UserRepository users;
    private final UsageDailyRepository usage;
    private final GenerationTaskRepository tasks;
    private final UpstreamPort upstream;
    private final YcProperties props;

    public void check(Long userId, String mediaType, long estimateMp) {
        AppUser user = users.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("会话已失效"));

        UpstreamPort.PointsSnapshot snapshot = upstream.points();
        long floor = props.getQuota().getPlatformFloorMp();
        if (snapshot.availableMp() - estimateMp < floor) {
            throw ApiException.platform("PLATFORM_LOW_BALANCE",
                    "平台可用额度不足（剩余 " + snapshot.availableMp() + " 毫积分），已暂停提交");
        }

        LocalDate today = LocalDate.now();
        if (user.getDailyQuotaMp() != null) {
            long spentToday = usage.sumSpent(userId, today, today);
            if (spentToday + estimateMp > user.getDailyQuotaMp()) {
                throw ApiException.quota("USER_QUOTA_EXCEEDED",
                        "你的今日配额不足，剩余 " + Math.max(0, user.getDailyQuotaMp() - spentToday) + " 毫积分",
                        Map.of("dailyQuotaMp", user.getDailyQuotaMp(), "spentTodayMp", spentToday,
                                "estimateMp", estimateMp));
            }
        }
        if (user.getMonthlyQuotaMp() != null) {
            long spentMonth = usage.sumSpent(userId, today.withDayOfMonth(1), today);
            if (spentMonth + estimateMp > user.getMonthlyQuotaMp()) {
                throw ApiException.quota("USER_QUOTA_EXCEEDED",
                        "你的本月配额不足，剩余 " + Math.max(0, user.getMonthlyQuotaMp() - spentMonth) + " 毫积分",
                        Map.of("monthlyQuotaMp", user.getMonthlyQuotaMp(), "spentMonthMp", spentMonth,
                                "estimateMp", estimateMp));
            }
        }

        boolean video = "video".equals(mediaType);
        int perUser = video ? props.getConcurrency().getPerUserVideo() : props.getConcurrency().getPerUserImage();
        int global = video ? props.getConcurrency().getGlobalVideo() : props.getConcurrency().getGlobalImage();

        long inflightUser = tasks.countByOwnerIdAndStateIn(userId, ACTIVE_STATES);
        if (inflightUser >= perUser) {
            throw ApiException.quota("TOO_MANY_INFLIGHT",
                    "你还有 " + inflightUser + " 个任务在进行中，请等待完成", Map.of("perUser", perUser));
        }
        long inflightAll = tasks.countByStateIn(ACTIVE_STATES);
        if (inflightAll >= global) {
            throw ApiException.quota("TOO_MANY_INFLIGHT",
                    "平台当前并发已满，请稍后重试", Map.of("global", global));
        }
    }
}
