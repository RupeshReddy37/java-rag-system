package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.ExtractionArtifactRecord;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExtractionArtifactRecordRepository extends JpaRepository<ExtractionArtifactRecord, UUID> {

    List<ExtractionArtifactRecord> findByDocumentVersionIdOrderByCreatedAtAsc(UUID documentVersionId);

    List<ExtractionArtifactRecord> findByTenantIdAndDocumentVersionIdOrderByCreatedAtAsc(
            String tenantId,
            UUID documentVersionId);

    void deleteByDocumentVersionId(UUID documentVersionId);
}
