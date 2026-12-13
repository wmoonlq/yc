package com.yc.studio.project;

import com.yc.studio.common.Current;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{publicId}/canvas")
@RequiredArgsConstructor
public class CanvasController {

    private final CanvasService canvas;

    public record AddNodeReq(String type) {
    }

    @GetMapping
    public CanvasService.CanvasView get(@PathVariable String publicId, HttpServletRequest request) {
        return canvas.canvas(Current.userId(request), publicId);
    }

    @PostMapping("/nodes")
    public ResponseEntity<CanvasService.NodeView> add(@PathVariable String publicId,
                                                      @RequestBody AddNodeReq req,
                                                      HttpServletRequest request) {
        CanvasService.NodeView view = canvas.addNode(Current.userId(request), publicId,
                req.type() == null ? "image" : req.type());
        return ResponseEntity.status(201).body(view);
    }

    @DeleteMapping("/nodes/{nodeId}")
    public ResponseEntity<Void> remove(@PathVariable String publicId, @PathVariable String nodeId,
                                       HttpServletRequest request) {
        canvas.removeNode(Current.userId(request), publicId, nodeId);
        return ResponseEntity.noContent().build();
    }
}
