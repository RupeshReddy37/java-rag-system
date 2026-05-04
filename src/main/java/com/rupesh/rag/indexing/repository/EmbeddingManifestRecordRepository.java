package com.rupesh.rag.indexing.repository;

import com.rupesh.rag.indexing.entity.EmbeddingManifestRecord;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmbeddingManifestRecordRepository extends JpaRepository<EmbeddingManifestRecord, UUID> {

    List<EmbeddingManifestRecord> findByDocumentVersionIdOrderByCreatedAtDesc(UUID documentVersionId);

    List<EmbeddingManifestRecord> findByTenantIdAndDocumentVersionIdOrderByCreatedAtDesc(
            String tenantId,
            UUID documentVersionId);

    void deleteByDocumentVersionId(UUID documentVersionId);
}
