package com.yc.studio.project;

import com.yc.studio.common.ApiException;
import com.yc.studio.common.Json;
import com.yc.studio.generation.GenerationTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CanvasService {

    private final CanvasNodeRepository nodes;
    private final ProjectService projects;
    private final ProjectRepository projectRepository;
    private final GenerationTaskRepository tasks;

    public record NodeView(String nodeId, String type, int x, int y, String outputDirectory) {
    }

    public record Viewport(double x, double y, double zoom) {
    }

    public record CanvasView(List<NodeView> nodes, Viewport viewport, int version) {
    }

    /** 节点活跃键必须带上项目，避免不同项目的同名节点互相阻塞。 */
    public static String activeKey(Project project, String nodeId) {
        return project.getPublicId() + ":" + nodeId;
    }

    @Transactional(readOnly = true)
    public CanvasView canvas(Long ownerId, String publicId) {
        Project p = projects.requireOwned(ownerId, publicId);
        return new CanvasView(list(p), viewport(p), (int) nodes.countByProjectId(p.getId()));
    }

    /** 拖动节点后持久化坐标，并同步上游画布文档。 */
    @Transactional
    public void updateNodePosition(Long ownerId, String publicId, String nodeId, int x, int y) {
        Project p = projects.requireOwned(ownerId, publicId);
        CanvasNode n = nodes.findByProjectIdAndNodeId(p.getId(), nodeId)
                .orElseThrow(() -> ApiException.notFound("节点"));
        n.setPositionX(x);
        n.setPositionY(y);
        nodes.save(n);
        projects.syncCanvas(p);
    }

    /** 视口只影响本地渲染，持久化但不推上游，避免每次平移都打上游。 */
    @Transactional
    public Viewport updateViewport(Long ownerId, String publicId, double x, double y, double zoom) {
        Project p = projects.requireOwned(ownerId, publicId);
        double clamped = Math.max(0.2, Math.min(3.0, zoom));
        p.setViewportJson(Json.write(Map.of("x", x, "y", y, "zoom", clamped)));
        p.setUpdatedAt(java.time.LocalDateTime.now());
        projectRepository.save(p);
        return new Viewport(x, y, clamped);
    }

    private Viewport viewport(Project p) {
        try {
            com.fasterxml.jackson.databind.JsonNode vp = Json.MAPPER.readTree(p.getViewportJson());
            return new Viewport(vp.path("x").asDouble(0), vp.path("y").asDouble(0),
                    vp.path("zoom").asDouble(1));
        } catch (Exception e) {
            return new Viewport(0, 0, 1);
        }
    }

    @Transactional
    public NodeView addNode(Long ownerId, String publicId, String type) {
        Project p = projects.requireOwned(ownerId, publicId);
        String nodeType;
        String prefix;
        if ("image".equals(type)) {
            nodeType = "remote-imageGenerationNode";
            prefix = "img-node-";
        } else if ("video".equals(type)) {
            nodeType = "remote-videoGenerationNode";
            prefix = "vid-node-";
        } else {
            throw ApiException.validation("type", "节点类型只支持 image / video");
        }
        int idIndex = nextIndex(p, prefix);
        // 布局用全局序号，避免 img-node-1 与 vid-node-1 落在同一点
        int layoutIndex = (int) nodes.countByProjectId(p.getId());
        String nodeId = prefix + idIndex;

        CanvasNode n = new CanvasNode();
        n.setProjectId(p.getId());
        n.setNodeId(nodeId);
        n.setNodeType(nodeType);
        n.setPositionX(100 + (layoutIndex % 5) * 280);
        n.setPositionY(100 + (layoutIndex / 5) * 240);
        n.setDataJson("{}");
        nodes.save(n);

        projects.syncCanvas(p);
        return new NodeView(nodeId, nodeType, n.getPositionX(), n.getPositionY(), "assets/" + nodeId);
    }

    @Transactional
    public void removeNode(Long ownerId, String publicId, String nodeId) {
        Project p = projects.requireOwned(ownerId, publicId);
        CanvasNode n = nodes.findByProjectIdAndNodeId(p.getId(), nodeId)
                .orElseThrow(() -> ApiException.notFound("节点"));
        if (tasks.existsByActiveNodeKey(activeKey(p, nodeId))) {
            throw ApiException.conflict("NODE_BUSY", "该节点正在生成中，请等待完成或先取消任务");
        }
        nodes.delete(n);
        projects.syncCanvas(p);
    }

    @Transactional(readOnly = true)
    public CanvasNode requireNode(Project p, String nodeId) {
        return nodes.findByProjectIdAndNodeId(p.getId(), nodeId)
                .orElseThrow(() -> ApiException.validation("nodeId",
                        "画布中不存在节点 " + nodeId + "，请先创建节点"));
    }

    private List<NodeView> list(Project p) {
        List<NodeView> out = new ArrayList<>();
        for (CanvasNode n : nodes.findByProjectIdOrderByIdAsc(p.getId())) {
            out.add(new NodeView(n.getNodeId(), n.getNodeType(), n.getPositionX(), n.getPositionY(),
                    "assets/" + n.getNodeId()));
        }
        return out;
    }

    private int nextIndex(Project p, String prefix) {
        int max = 0;
        for (CanvasNode n : nodes.findByProjectIdOrderByIdAsc(p.getId())) {
            if (n.getNodeId().startsWith(prefix)) {
                try {
                    max = Math.max(max, Integer.parseInt(n.getNodeId().substring(prefix.length())));
                } catch (NumberFormatException ignored) {
                    // ignore malformed
                }
            }
        }
        return max + 1;
    }
}
