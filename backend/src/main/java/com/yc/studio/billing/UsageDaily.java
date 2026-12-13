package com.yc.studio.billing;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "usage_daily", uniqueConstraints = {
        @UniqueConstraint(name = "uk_usage_user_day", columnNames = {"user_id", "stat_day"})
}, indexes = @Index(name = "idx_usage_day", columnList = "stat_day"))
@Getter
@Setter
@NoArgsConstructor
public class UsageDaily {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "stat_day", nullable = false)
    private LocalDate statDay;

    @Column(name = "spent_mp", nullable = false)
    private long spentMp;

    @Column(name = "task_count", nullable = false)
    private int taskCount;

    @Column(name = "failed_count", nullable = false)
    private int failedCount;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();
}
