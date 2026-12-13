package com.yc.studio.project;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yc.studio.common.ApiException;
import com.yc.studio.common.Ids;
import com.yc.studio.common.Json;
import com.yc.studio.generation.GenerationTaskRepository;
import com.yc.studio.upstream.UpstreamPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ProjectService {

    private static final List<String> RATIOS = List.of("16:9", "9:16", "1:1", "4:3", "3:4", "3:2", "2:3");
    private static final List<String> RESOLUTIONS = List.of("480p", "720p", "1080p");
    private static final List<String> ACTIVE_STATES = List.of(
            "SUBMITTING", "SUBMIT_UNKNOWN", "RUNNING", "INTERRUPTED");

    private final ProjectRepository projects;
    private final CanvasNodeRepository nodes;
    private final GenerationTaskRepository tasks;
    private final UpstreamPort upstream;

    public record ProjectView(String publicId, String name, String ratio, String resolution,
                              long nodeCount, LocalDateTime createdAt) {
    }

    @Transactional
    public ProjectView create(Long ownerId, String name, String ratio, String resolution) {
        if (name == null || name.isBlank() || name.length() > 60) {
            throw ApiException.validation("name", "项目名长度需在 1-60 之间");
        }
        String r = ratio == null ? "16:9" : ratio;
        String res = resolution == null ? "720p" : resolution;
        if (!RATIOS.contains(r)) {
            throw ApiException.validation("ratio", "不支持的比例: " + r);
        }
        if (!RESOLUTIONS.contains(res)) {
            throw ApiException.validation("resolution", "不支持的分辨率: " + res);
        }
        String upstreamId = upstream.createProject(name, r, res, "{}");

        Project p = new Project();
        p.setPublicId(Ids.ulid());
        p.setOwnerId(ownerId);
        p.setUpstreamId(upstreamId);
        p.setName(name);
        p.setMode("manual");
        p.setRatio(r);
        p.setResolution(res);
        p.setStyleJson("{}");
        p.setStatus("ACTIVE");
        projects.save(p);
        return toView(p);
    }

    @Transactional(readOnly = true)
    public List<ProjectView> list(Long ownerId) {
        return projects.findByOwnerIdAndStatusOrderByIdDesc(ownerId, "ACTIVE").stream()
                .map(this::toView)
                .toList();
    }

    @Transactional
    public void delete(Long ownerId, String publicId, boolean force) {
        Project p = requireOwned(ownerId, publicId);
        long active = tasks.countByProjectIdAndStateIn(p.getId(), ACTIVE_STATES);
        if (active > 0 && !force) {
            throw ApiException.conflict("PROJECT_HAS_ACTIVE_TASKS",
                    "该项目还有 " + active + " 个进行中的任务，确认后可使用强制删除",
                    java.util.Map.of("activeTasks", active));
        }
        p.setStatus("DELETED");
        p.setUpdatedAt(LocalDateTime.now());
        if (p.getUpstreamId() != null) {
            try {
                upstream.deleteProject(p.getUpstreamId());
            } catch (Exception ignored) {
                // 上游删除失败不阻塞本地软删除
            }
        }
    }

    @Transactional(readOnly = true)
    public Project requireOwned(Long ownerId, String publicId) {
        return projects.findByPublicIdAndOwnerId(publicId, ownerId)
                .orElseThrow(() -> ApiException.notFound("项目"));
    }

    @Transactional(readOnly = true)
    public Project require(String publicId) {
        return projects.findByPublicId(publicId).orElseThrow(() -> ApiException.notFound("项目"));
    }

    public ProjectView toView(Project p) {
        return new ProjectView(p.getPublicId(), p.getName(), p.getRatio(), p.getResolution(),
                nodes.countByProjectId(p.getId()), p.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public void syncCanvas(Project p) {
        List<CanvasNode> list = nodes.findByProjectIdOrderByIdAsc(p.getId());
        ObjectNode doc = Json.MAPPER.createObjectNode();
        doc.put("toonflowCanvas", true);
        ArrayNode arr = doc.putArray("nodes");
        for (CanvasNode n : list) {
            ObjectNode node = arr.addObject();
            node.put("id", n.getNodeId());
            node.put("type", n.getNodeType());
            ObjectNode pos = node.putObject("position");
            pos.put("x", n.getPositionX());
            pos.put("y", n.getPositionY());
            node.set("data", Json.MAPPER.createObjectNode());
        }
        // v1 不支持连线编辑，显式写空数组保证上游兼容（FR-012b）
        doc.putArray("edges");
        ObjectNode viewport = doc.putObject("viewport");
        try {
            com.fasterxml.jackson.databind.JsonNode vp = Json.MAPPER.readTree(p.getViewportJson());
            viewport.put("x", vp.path("x").asDouble(0));
            viewport.put("y", vp.path("y").asDouble(0));
            viewport.put("zoom", vp.path("zoom").asDouble(1));
        } catch (Exception e) {
            viewport.put("x", 0);
            viewport.put("y", 0);
            viewport.put("zoom", 1);
        }
        upstream.writeCanvas(p.getUpstreamId(), Json.write(doc));
    }
}
