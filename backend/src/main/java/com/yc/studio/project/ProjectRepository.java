package com.yc.studio.project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProjectRepository extends JpaRepository<Project, Long> {

    Optional<Project> findByPublicIdAndOwnerId(String publicId, Long ownerId);

    Optional<Project> findByPublicId(String publicId);

    List<Project> findByOwnerIdAndStatusOrderByIdDesc(Long ownerId, String status);

    List<Project> findByStatusOrderByIdDesc(String status);

    Optional<Project> findByUpstreamId(String upstreamId);
}
