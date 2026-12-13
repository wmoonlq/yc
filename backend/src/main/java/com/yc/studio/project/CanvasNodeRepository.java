package com.yc.studio.project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CanvasNodeRepository extends JpaRepository<CanvasNode, Long> {

    List<CanvasNode> findByProjectIdOrderByIdAsc(Long projectId);

    Optional<CanvasNode> findByProjectIdAndNodeId(Long projectId, String nodeId);

    boolean existsByProjectIdAndNodeId(Long projectId, String nodeId);

    long countByProjectId(Long projectId);
}
