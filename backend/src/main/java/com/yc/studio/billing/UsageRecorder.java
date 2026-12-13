package com.yc.studio.billing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 本地记账：上游账单是账号级的，无法按用户拆分，因此"谁花了多少"必须在这里落账。
 * 写入时机 = 任务进入终态（此时才拿到真实 cost）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsageRecorder {

    private final UsageDailyRepository repository;

    @Transactional
    public void record(Long userId, long costMp, boolean failed) {
        LocalDate today = LocalDate.now();
        UsageDaily usage = repository.findForUpdate(userId, today).orElseGet(() -> {
            UsageDaily created = new UsageDaily();
            created.setUserId(userId);
            created.setStatDay(today);
            created.setSpentMp(0);
            created.setTaskCount(0);
            created.setFailedCount(0);
            return repository.saveAndFlush(created);
        });
        usage.setSpentMp(usage.getSpentMp() + Math.max(0, costMp));
        usage.setTaskCount(usage.getTaskCount() + 1);
        if (failed) {
            usage.setFailedCount(usage.getFailedCount() + 1);
        }
        usage.setUpdatedAt(LocalDateTime.now());
        log.debug("usage recorded user={} cost={}mp failed={}", userId, costMp, failed);
    }
}
