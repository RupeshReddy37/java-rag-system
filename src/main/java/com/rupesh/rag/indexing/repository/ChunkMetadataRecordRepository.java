package com.rupesh.rag.indexing.repository;

import com.rupesh.rag.indexing.entity.ChunkMetadataRecord;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChunkMetadataRecordRepository extends JpaRepository<ChunkMetadataRecord, UUID> {

    List<ChunkMetadataRecord> findByDocumentVersionIdOrderByChunkIndexAsc(UUID documentVersionId);

    List<ChunkMetadataRecord> findByChunkIdIn(List<UUID> chunkIds);

    List<ChunkMetadataRecord> findByDocumentVersionIdAndChunkIndexBetween(UUID documentVersionId, int start, int end);

    void deleteByDocumentVersionId(UUID documentVersionId);
}
