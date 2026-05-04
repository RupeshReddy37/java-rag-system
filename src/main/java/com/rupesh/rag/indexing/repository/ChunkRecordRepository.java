package com.rupesh.rag.indexing.repository;

import com.rupesh.rag.indexing.entity.ChunkRecord;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChunkRecordRepository extends JpaRepository<ChunkRecord, UUID> {

    List<ChunkRecord> findByDocumentVersionIdOrderByChunkOrdinalAsc(UUID documentVersionId);

    List<ChunkRecord> findByTenantIdAndDocumentVersionIdOrderByChunkOrdinalAsc(
            String tenantId,
            UUID documentVersionId);

    void deleteByDocumentVersionId(UUID documentVersionId);

    long countByDocumentVersionId(UUID documentVersionId);
}
