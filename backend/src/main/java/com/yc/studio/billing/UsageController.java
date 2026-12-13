package com.yc.studio.billing;

import com.yc.studio.auth.AppUser;
import com.yc.studio.auth.UserRepository;
import com.yc.studio.common.ApiException;
import com.yc.studio.common.Current;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/usage")
@RequiredArgsConstructor
public class UsageController {

    private final UsageDailyRepository usage;
    private final UserRepository users;

    public record DailyItem(String day, String spentMp, int taskCount, int failedCount) {
    }

    public record UsageView(String from, String to, String spentMp, String spentPoints,
                            int taskCount, int failedCount,
                            Long dailyQuotaMp, Long monthlyQuotaMp,
                            double dailyUsedPct, double monthlyUsedPct,
                            List<DailyItem> items) {
    }

    @GetMapping("/me")
    public UsageView me(@RequestParam(required = false) String from,
                        @RequestParam(required = false) String to,
                        HttpServletRequest request) {
        Long userId = Current.userId(request);
        AppUser user = users.findById(userId).orElseThrow(() -> ApiException.unauthorized("会话已失效"));
        LocalDate today = LocalDate.now();
        LocalDate start = from == null || from.isBlank() ? today.withDayOfMonth(1) : LocalDate.parse(from);
        LocalDate end = to == null || to.isBlank() ? today : LocalDate.parse(to);

        List<UsageDaily> rows = usage.findByUserIdAndStatDayBetweenOrderByStatDayAsc(userId, start, end);
        long spent = rows.stream().mapToLong(UsageDaily::getSpentMp).sum();
        int taskCount = rows.stream().mapToInt(UsageDaily::getTaskCount).sum();
        int failed = rows.stream().mapToInt(UsageDaily::getFailedCount).sum();
        long monthSpent = usage.sumSpent(userId, today.withDayOfMonth(1), today);
        long todaySpent = usage.sumSpent(userId, today, today);

        List<DailyItem> items = new ArrayList<>();
        rows.forEach(r -> items.add(new DailyItem(r.getStatDay().toString(),
                String.valueOf(r.getSpentMp()), r.getTaskCount(), r.getFailedCount())));

        return new UsageView(start.toString(), end.toString(), String.valueOf(spent), points(spent),
                taskCount, failed, user.getDailyQuotaMp(), user.getMonthlyQuotaMp(),
                pct(todaySpent, user.getDailyQuotaMp()), pct(monthSpent, user.getMonthlyQuotaMp()), items);
    }

    static String points(long mp) {
        return String.format("%.3f", mp / 1000.0);
    }

    static double pct(long used, Long quota) {
        if (quota == null || quota <= 0) {
            return 0;
        }
        return Math.round(used * 1000.0 / quota) / 10.0;
    }
}
