package com.yc.studio.generation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GenerationTaskRepository extends JpaRepository<GenerationTask, Long> {

    Optional<GenerationTask> findByTaskId(String taskId);

    Optional<GenerationTask> findByTaskIdAndOwnerId(String taskId, Long ownerId);

    Page<GenerationTask> findByOwnerIdOrderByIdDesc(Long ownerId, Pageable pageable);

    Page<GenerationTask> findByOwnerIdAndStateOrderByIdDesc(Long ownerId, String state, Pageable pageable);

    Page<GenerationTask> findByOwnerIdAndMediaTypeOrderByIdDesc(Long ownerId, String mediaType, Pageable pageable);

    Page<GenerationTask> findByOwnerIdAndStateAndMediaTypeOrderByIdDesc(
            Long ownerId, String state, String mediaType, Pageable pageable);

    Page<GenerationTask> findAllByOrderByIdDesc(Pageable pageable);

    List<GenerationTask> findByStateInAndNextPollAtBeforeOrderByNextPollAtAsc(
            Collection<String> states, LocalDateTime before, Pageable pageable);

    long countByProjectIdAndStateIn(Long projectId, Collection<String> states);

    long countByOwnerIdAndStateIn(Long ownerId, Collection<String> states);

    long countByStateIn(Collection<String> states);

    boolean existsByActiveNodeKey(String activeNodeKey);
}
