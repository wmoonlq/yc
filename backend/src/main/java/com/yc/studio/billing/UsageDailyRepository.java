package com.yc.studio.billing;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface UsageDailyRepository extends JpaRepository<UsageDaily, Long> {

    Optional<UsageDaily> findByUserIdAndStatDay(Long userId, LocalDate statDay);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UsageDaily u where u.userId = :userId and u.statDay = :day")
    Optional<UsageDaily> findForUpdate(@Param("userId") Long userId, @Param("day") LocalDate day);

    List<UsageDaily> findByUserIdAndStatDayBetweenOrderByStatDayAsc(Long userId, LocalDate from, LocalDate to);

    List<UsageDaily> findByStatDayBetweenOrderByStatDayAsc(LocalDate from, LocalDate to);

    @Query("select coalesce(sum(u.spentMp), 0) from UsageDaily u where u.userId = :userId and u.statDay between :from and :to")
    long sumSpent(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select coalesce(sum(u.taskCount), 0) from UsageDaily u where u.userId = :userId and u.statDay between :from and :to")
    long sumTasks(@Param("userId") Long userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select coalesce(sum(u.spentMp), 0) from UsageDaily u where u.statDay between :from and :to")
    long sumSpentAll(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
