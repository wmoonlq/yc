package com.yc.studio.project;

import com.yc.studio.common.ApiException;
import com.yc.studio.generation.GenerationTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CanvasService {

    private final CanvasNodeRepository nodes;
    private final ProjectService projects;
    private final GenerationTaskRepository tasks;

    public record NodeView(String nodeId, String type, int x, int y, String outputDirectory) {
    }

    public record CanvasView(List<NodeView> nodes, int version) {
    }

    /** 节点活跃键必须带上项目，避免不同项目的同名节点互相阻塞。 */
    public static String activeKey(Project project, String nodeId) {
        return project.getPublicId() + ":" + nodeId;
    }

    @Transactional(readOnly = true)
    public CanvasView canvas(Long ownerId, String publicId) {
        Project p = projects.requireOwned(ownerId, publicId);
        return new CanvasView(list(p), (int) nodes.countByProjectId(p.getId()));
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
        int index = nextIndex(p, prefix);
        String nodeId = prefix + index;

        CanvasNode n = new CanvasNode();
        n.setProjectId(p.getId());
        n.setNodeId(nodeId);
        n.setNodeType(nodeType);
        n.setPositionX(100 + (index % 5) * 260);
        n.setPositionY(100 + (index / 5) * 200);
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
