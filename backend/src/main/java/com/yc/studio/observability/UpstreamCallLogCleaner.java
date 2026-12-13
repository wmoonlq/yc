package com.yc.studio.observability;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 留痕只保留最近 30 天，每天凌晨 3:30 清理，避免表无限增长。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpstreamCallLogCleaner {

    static final int RETENTION_DAYS = 30;

    private final UpstreamCallLogRepository logs;

    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purgeExpired() {
        LocalDateTime threshold = LocalDateTime.now().minusDays(RETENTION_DAYS);
        long expired = logs.countByCreatedAtBefore(threshold);
        if (expired == 0) {
            return;
        }
        int removed = logs.deleteOlderThan(threshold);
        log.info("upstream call log purge: removed={} threshold={}", removed, threshold);
    }
}
