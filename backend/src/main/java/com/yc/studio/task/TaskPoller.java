package com.yc.studio.task;

import com.yc.studio.billing.UsageRecorder;
import com.yc.studio.generation.GenerationTask;
import com.yc.studio.generation.GenerationTaskRepository;
import com.yc.studio.project.Project;
import com.yc.studio.project.ProjectRepository;
import com.yc.studio.upstream.UpstreamPort;
import com.yc.studio.upstream.UpstreamPort.TaskStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 服务端唯一的上游轮询者。
 * <p>浏览器不直接轮询上游，因此上游 QPS 与在线人数无关（FR-055）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TaskPoller {

    private static final List<String> POLLABLE =
            List.of(GenerationTask.STATE_SUBMITTING, GenerationTask.STATE_SUBMIT_UNKNOWN,
                    GenerationTask.STATE_RUNNING);

    private final GenerationTaskRepository tasks;
    private final ProjectRepository projects;
    private final UpstreamPort upstream;
    private final UsageRecorder usageRecorder;

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void tick() {
        try {
            List<GenerationTask> due = tasks.findByStateInAndNextPollAtBeforeOrderByNextPollAtAsc(
                    POLLABLE, LocalDateTime.now(), PageRequest.of(0, 50));
            if (due.isEmpty()) {
                return;
            }
            Map<Long, List<GenerationTask>> byProject = due.stream()
                    .collect(Collectors.groupingBy(GenerationTask::getProjectId));

            for (Map.Entry<Long, List<GenerationTask>> entry : byProject.entrySet()) {
                Project project = projects.findById(entry.getKey()).orElse(null);
                List<GenerationTask> list = entry.getValue();
                if (project == null || project.getUpstreamId() == null) {
                    list.forEach(t -> fail(t, "PROJECT_MISSING", "项目已不存在"));
                    continue;
                }
                List<String> ids = list.stream().map(GenerationTask::getTaskId).toList();
                try {
                    Map<String, TaskStatus> statuses = upstream.status(project.getUpstreamId(), ids);
                    for (GenerationTask task : list) {
                        apply(task, statuses.get(task.getTaskId()));
                    }
                } catch (Exception e) {
                    list.forEach(t -> backoff(t, e.getMessage()));
                }
            }
        } catch (Exception e) {
            log.error("task poller tick failed", e);
        }
    }

    private void apply(GenerationTask task, TaskStatus status) {
        task.setAttempts(task.getAttempts() + 1);
        task.setLastPollAt(LocalDateTime.now());
        if (status == null) {
            backoff(task, "上游未返回该任务状态");
            return;
        }
        String state = status.state() == null ? "running" : status.state();
        task.setUpstreamState(state);
        switch (state) {
            case "succeeded" -> {
                long cost = status.costMp() > 0 ? status.costMp() : value(task.getPriceEstimateMp());
                finish(task, GenerationTask.STATE_SUCCEEDED, status.resultPath(), cost, false, null);
            }
            case "failed" -> finish(task, GenerationTask.STATE_FAILED, null, 0, true, status.message());
            case "cancelled" -> finish(task, GenerationTask.STATE_CANCELLED, null, 0, false, null);
            case "interrupted" -> finish(task, GenerationTask.STATE_INTERRUPTED, status.resultPath(),
                    status.costMp(), false, status.message());
            default -> {
                task.setState(GenerationTask.STATE_RUNNING);
                task.setSubmitState("SUBMITTED");
                task.setFailStreak(0);
                task.setNextPollAt(LocalDateTime.now().plusSeconds(pollInterval(task.getMediaType())));
            }
        }
    }

    private void finish(GenerationTask task, String state, String resultPath, long cost,
                        boolean failed, String message) {
        if (task.isTerminal()) {
            return;
        }
        task.setState(state);
        task.setUpstreamState(task.getUpstreamState() == null ? state.toLowerCase(Locale.ROOT) : task.getUpstreamState());
        task.setResultPath(resultPath);
        task.setCostMp(cost);
        task.setFinishedAt(LocalDateTime.now());
        task.setNextPollAt(null);
        task.setActiveNodeKey(null);
        if (failed) {
            task.setErrorCode("UPSTREAM_FAILED");
            task.setErrorMessage(message == null ? "上游生成失败" : message);
        } else if (GenerationTask.STATE_INTERRUPTED.equals(state)) {
            task.setErrorCode("INTERRUPTED");
            task.setErrorMessage(message == null ? "上游超时或服务重启，结果待核对" : message);
        }
        usageRecorder.record(task.getOwnerId(), cost, failed);
        log.info("task finished id={} state={} cost={}mp", task.getTaskId(), state, cost);
    }

    private void fail(GenerationTask task, String code, String message) {
        if (task.isTerminal()) {
            return;
        }
        task.setState(GenerationTask.STATE_FAILED);
        task.setErrorCode(code);
        task.setErrorMessage(message);
        task.setFinishedAt(LocalDateTime.now());
        task.setNextPollAt(null);
        task.setActiveNodeKey(null);
        task.setCostMp(0L);
        usageRecorder.record(task.getOwnerId(), 0, true);
    }

    private void backoff(GenerationTask task, String message) {
        int streak = task.getFailStreak() + 1;
        task.setFailStreak(streak);
        long delay = Math.min(60, 1L << Math.min(streak, 6));
        task.setNextPollAt(LocalDateTime.now().plusSeconds(delay));
        if (streak == 1) {
            log.warn("poll failed task={} err={} next={}s", task.getTaskId(), message, delay);
        }
    }

    private static long pollInterval(String mediaType) {
        return "video".equals(mediaType) ? 4 : 2;
    }

    private static long value(Long v) {
        return v == null ? 0 : v;
    }
}
