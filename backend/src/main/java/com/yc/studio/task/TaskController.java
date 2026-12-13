package com.yc.studio.task;

import com.yc.studio.common.Current;
import com.yc.studio.generation.TaskView;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/generations")
@RequiredArgsConstructor
public class TaskController {

    private final TaskService tasks;

    @GetMapping
    public TaskService.PageView list(@RequestParam(defaultValue = "1") int page,
                                     @RequestParam(defaultValue = "20") int pageSize,
                                     @RequestParam(required = false) String state,
                                     @RequestParam(required = false) String mediaType,
                                     HttpServletRequest request) {
        return tasks.list(Current.userId(request), state, mediaType, page, pageSize);
    }

    @GetMapping("/{taskId}")
    public TaskView detail(@PathVariable String taskId, HttpServletRequest request) {
        return tasks.detail(Current.userId(request), taskId);
    }

    @PostMapping("/{taskId}/cancel")
    public TaskView cancel(@PathVariable String taskId, HttpServletRequest request) {
        return tasks.cancel(Current.userId(request), taskId);
    }

    @PostMapping("/{taskId}/recheck")
    public TaskView recheck(@PathVariable String taskId, HttpServletRequest request) {
        return tasks.recheck(Current.userId(request), taskId);
    }
}
