package com.yc.studio.task;

import com.yc.studio.common.ApiException;
import com.yc.studio.generation.GenerationTask;
import com.yc.studio.generation.GenerationTaskRepository;
import com.yc.studio.generation.TaskView;
import com.yc.studio.project.Project;
import com.yc.studio.project.ProjectRepository;
import com.yc.studio.upstream.UpstreamPort;
import com.yc.studio.upstream.UpstreamPort.TaskStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TaskService {

    private final GenerationTaskRepository tasks;
    private final ProjectRepository projects;
    private final UpstreamPort upstream;

    public record PageView(List<TaskView> items, int page, int pageSize, long total) {
    }

    @Transactional(readOnly = true)
    public PageView list(Long ownerId, String state, String mediaType, int page, int pageSize) {
        Pageable pageable = PageRequest.of(Math.max(0, page - 1), Math.min(100, Math.max(1, pageSize)));
        Page<GenerationTask> result;
        if (state != null && !state.isBlank() && mediaType != null && !mediaType.isBlank()) {
            result = tasks.findByOwnerIdAndStateAndMediaTypeOrderByIdDesc(ownerId, state, mediaType, pageable);
        } else if (state != null && !state.isBlank()) {
            result = tasks.findByOwnerIdAndStateOrderByIdDesc(ownerId, state, pageable);
        } else if (mediaType != null && !mediaType.isBlank()) {
            result = tasks.findByOwnerIdAndMediaTypeOrderByIdDesc(ownerId, mediaType, pageable);
        } else {
            result = tasks.findByOwnerIdOrderByIdDesc(ownerId, pageable);
        }
        Map<Long, String> projectIds = projectPublicIds(result.getContent());
        List<TaskView> items = result.getContent().stream()
                .map(t -> TaskView.of(t, projectIds.get(t.getProjectId())))
                .toList();
        return new PageView(items, page, pageable.getPageSize(), result.getTotalElements());
    }

    @Transactional(readOnly = true)
    public TaskView detail(Long ownerId, String taskId) {
        GenerationTask task = tasks.findByTaskIdAndOwnerId(taskId, ownerId)
                .orElseThrow(() -> ApiException.notFound("任务"));
        Project project = projects.findById(task.getProjectId()).orElse(null);
        return TaskView.of(task, project == null ? null : project.getPublicId());
    }

    @Transactional
    public TaskView cancel(Long ownerId, String taskId) {
        GenerationTask task = tasks.findByTaskIdAndOwnerId(taskId, ownerId)
                .orElseThrow(() -> ApiException.notFound("任务"));
        if (task.isTerminal()) {
            throw ApiException.conflict("TASK_NOT_CANCELLABLE", "任务已结束，无法取消");
        }
        Project project = projects.findById(task.getProjectId())
                .orElseThrow(() -> ApiException.notFound("项目"));
        try {
            upstream.cancel(project.getUpstreamId(), taskId);
        } catch (Exception ignored) {
            // 上游取消失败也允许本地收口，避免任务永远挂着
        }
        task.setState(GenerationTask.STATE_CANCELLED);
        task.setUpstreamState("cancelled");
        task.setFinishedAt(LocalDateTime.now());
        task.setNextPollAt(null);
        task.setActiveNodeKey(null);
        task.setCostMp(0L);
        return TaskView.of(task, project.getPublicId());
    }

    @Transactional
    public TaskView recheck(Long ownerId, String taskId) {
        GenerationTask task = tasks.findByTaskIdAndOwnerId(taskId, ownerId)
                .orElseThrow(() -> ApiException.notFound("任务"));
        if (!GenerationTask.STATE_INTERRUPTED.equals(task.getState())) {
            throw ApiException.conflict("TASK_NOT_INTERRUPTED", "只有「结果待核对」状态的任务需要核对");
        }
        Project project = projects.findById(task.getProjectId())
                .orElseThrow(() -> ApiException.notFound("项目"));
        Map<String, TaskStatus> statuses = upstream.status(project.getUpstreamId(), List.of(taskId));
        TaskStatus status = statuses.get(taskId);
        if (status != null && "succeeded".equals(status.state())) {
            task.setState(GenerationTask.STATE_SUCCEEDED);
            task.setResultPath(status.resultPath());
            task.setErrorMessage(null);
            task.setErrorCode(null);
            if (status.costMp() > 0) {
                task.setCostMp(status.costMp());
            }
        }
        return TaskView.of(task, project.getPublicId());
    }

    private Map<Long, String> projectPublicIds(List<GenerationTask> list) {
        List<Long> ids = list.stream().map(GenerationTask::getProjectId).distinct().toList();
        return projects.findAllById(ids).stream()
                .collect(Collectors.toMap(Project::getId, Project::getPublicId));
    }
}
