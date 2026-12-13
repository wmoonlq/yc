package com.yc.studio.billing;

import com.yc.studio.auth.AppUser;
import com.yc.studio.auth.UserRepository;
import com.yc.studio.common.ApiException;
import com.yc.studio.common.Current;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final UserRepository users;
    private final UsageDailyRepository usage;

    public record UserAdminView(String username, String displayName, String role, String status,
                                Long dailyQuotaMp, Long monthlyQuotaMp, String spentTodayMp) {
    }

    public record PatchUserReq(Long dailyQuotaMp, Long monthlyQuotaMp, String status) {
    }

    public record UserUsageView(String username, String displayName, String spentMp, int taskCount,
                                double sharePct) {
    }

    public record AdminUsageView(String from, String to, String totalSpentMp, int totalTasks,
                                 List<UserUsageView> byUser) {
    }

    @GetMapping("/users")
    public List<UserAdminView> users(HttpServletRequest request) {
        requireAdmin(request);
        LocalDate today = LocalDate.now();
        List<UserAdminView> out = new ArrayList<>();
        for (AppUser u : users.findAllByOrderByIdAsc()) {
            long spentToday = usage.sumSpent(u.getId(), today, today);
            out.add(new UserAdminView(u.getUsername(), u.getDisplayName(), u.getRole(), u.getStatus(),
                    u.getDailyQuotaMp(), u.getMonthlyQuotaMp(), String.valueOf(spentToday)));
        }
        return out;
    }

    @PatchMapping("/users/{username}")
    @Transactional
    public UserAdminView patch(@PathVariable String username, @RequestBody PatchUserReq req,
                               HttpServletRequest request) {
        requireAdmin(request);
        AppUser u = users.findByUsername(username).orElseThrow(() -> ApiException.notFound("用户"));
        if (req.dailyQuotaMp() != null) {
            u.setDailyQuotaMp(req.dailyQuotaMp());
        }
        if (req.monthlyQuotaMp() != null) {
            u.setMonthlyQuotaMp(req.monthlyQuotaMp());
        }
        if (req.status() != null && !req.status().isBlank()) {
            if (!"ACTIVE".equals(req.status()) && !"DISABLED".equals(req.status())) {
                throw ApiException.validation("status", "状态只支持 ACTIVE / DISABLED");
            }
            u.setStatus(req.status());
        }
        u.setUpdatedAt(java.time.LocalDateTime.now());
        long spentToday = usage.sumSpent(u.getId(), LocalDate.now(), LocalDate.now());
        return new UserAdminView(u.getUsername(), u.getDisplayName(), u.getRole(), u.getStatus(),
                u.getDailyQuotaMp(), u.getMonthlyQuotaMp(), String.valueOf(spentToday));
    }

    @GetMapping("/usage")
    public AdminUsageView usage(@RequestParam(required = false) String from,
                                @RequestParam(required = false) String to,
                                HttpServletRequest request) {
        requireAdmin(request);
        LocalDate today = LocalDate.now();
        LocalDate start = from == null || from.isBlank() ? today.withDayOfMonth(1) : LocalDate.parse(from);
        LocalDate end = to == null || to.isBlank() ? today : LocalDate.parse(to);

        List<UsageDaily> rows = usage.findByStatDayBetweenOrderByStatDayAsc(start, end);
        Map<Long, long[]> byUser = new HashMap<>();
        for (UsageDaily r : rows) {
            long[] acc = byUser.computeIfAbsent(r.getUserId(), k -> new long[2]);
            acc[0] += r.getSpentMp();
            acc[1] += r.getTaskCount();
        }
        long totalSpent = byUser.values().stream().mapToLong(a -> a[0]).sum();
        int totalTasks = (int) byUser.values().stream().mapToLong(a -> a[1]).sum();

        List<UserUsageView> list = new ArrayList<>();
        for (AppUser u : users.findAllByOrderByIdAsc()) {
            long[] acc = byUser.getOrDefault(u.getId(), new long[2]);
            if (acc[0] == 0 && acc[1] == 0) {
                continue;
            }
            double share = totalSpent == 0 ? 0 : Math.round(acc[0] * 1000.0 / totalSpent) / 10.0;
            list.add(new UserUsageView(u.getUsername(), u.getDisplayName(),
                    String.valueOf(acc[0]), (int) acc[1], share));
        }
        list.sort((a, b) -> Long.compare(Long.parseLong(b.spentMp()), Long.parseLong(a.spentMp())));
        return new AdminUsageView(start.toString(), end.toString(), String.valueOf(totalSpent), totalTasks, list);
    }

    private void requireAdmin(HttpServletRequest request) {
        if (!Current.isAdmin(request)) {
            throw ApiException.forbidden("FORBIDDEN", "需要管理员权限");
        }
    }
}
