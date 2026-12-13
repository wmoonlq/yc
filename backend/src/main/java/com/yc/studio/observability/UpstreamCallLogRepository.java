package com.yc.studio.observability;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface UpstreamCallLogRepository extends JpaRepository<UpstreamCallLog, Long> {

    List<UpstreamCallLog> findTop100ByOrderByIdDesc();

    long countByCreatedAtBefore(LocalDateTime threshold);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from UpstreamCallLog l where l.createdAt < :threshold")
    int deleteOlderThan(@Param("threshold") LocalDateTime threshold);
}
