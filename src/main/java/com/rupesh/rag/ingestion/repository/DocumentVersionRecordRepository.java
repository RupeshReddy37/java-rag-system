package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentVersionRecordRepository extends JpaRepository<DocumentVersionRecord, UUID> {

    List<DocumentVersionRecord> findByDocumentIdOrderByVersionNumberDesc(UUID documentId);

    Optional<DocumentVersionRecord> findByDocumentIdAndVersionNumber(UUID documentId, Integer versionNumber);

    List<DocumentVersionRecord> findByStatus(DocumentVersionStatus status);
}
