package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;

public interface DocumentVersionRecordRepository extends JpaRepository<DocumentVersionRecord, UUID> {

    List<DocumentVersionRecord> findByDocumentIdOrderByVersionNumberDesc(UUID documentId);

    Optional<DocumentVersionRecord> findByDocumentIdAndVersionNumber(UUID documentId, Integer versionNumber);

    Optional<DocumentVersionRecord> findByTenantIdAndDocumentIdAndVersionNumber(
            String tenantId,
            UUID documentId,
            Integer versionNumber);

    List<DocumentVersionRecord> findByStatus(DocumentVersionStatus status);

    List<DocumentVersionRecord> findByStatusOrderByCreatedAtAsc(
            DocumentVersionStatus status,
            Pageable pageable);
}
