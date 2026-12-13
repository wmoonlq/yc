package com.yc.studio.project;

import com.yc.studio.common.Current;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projects;

    public record CreateReq(@NotBlank String name, String ratio, String resolution) {
    }

    @PostMapping
    public ResponseEntity<ProjectService.ProjectView> create(@RequestBody @Valid CreateReq req,
                                                             HttpServletRequest request) {
        ProjectService.ProjectView view = projects.create(Current.userId(request), req.name(), req.ratio(), req.resolution());
        return ResponseEntity.status(201).body(view);
    }

    @GetMapping
    public List<ProjectService.ProjectView> list(HttpServletRequest request) {
        return projects.list(Current.userId(request));
    }

    @DeleteMapping("/{publicId}")
    public ResponseEntity<Void> delete(@PathVariable String publicId,
                                       @RequestParam(defaultValue = "false") boolean force,
                                       HttpServletRequest request) {
        projects.delete(Current.userId(request), publicId, force);
        return ResponseEntity.noContent().build();
    }
}
