package com.rupesh.rag.document.repository;

import com.rupesh.rag.document.entity.IngestionLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface IngestionLogRepository extends JpaRepository<IngestionLogEntity, UUID> {

    List<IngestionLogEntity> findByDocumentIdOrderByCreatedAtAsc(UUID documentId);
}
