package com.yc.studio.text;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TextRequestRepository extends JpaRepository<TextRequest, Long> {

    Optional<TextRequest> findByRequestId(String requestId);

    Page<TextRequest> findByOwnerIdOrderByIdDesc(Long ownerId, Pageable pageable);
}
