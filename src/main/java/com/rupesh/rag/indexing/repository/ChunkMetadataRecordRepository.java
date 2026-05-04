package com.rupesh.rag.indexing.repository;

import com.rupesh.rag.indexing.entity.ChunkMetadataRecord;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChunkMetadataRecordRepository extends JpaRepository<ChunkMetadataRecord, UUID> {

    List<ChunkMetadataRecord> findByDocumentVersionIdOrderByChunkIndexAsc(UUID documentVersionId);

    List<ChunkMetadataRecord> findByTenantIdAndDocumentVersionIdOrderByChunkIndexAsc(
            String tenantId,
            UUID documentVersionId);

    List<ChunkMetadataRecord> findByChunkIdIn(List<UUID> chunkIds);

    List<ChunkMetadataRecord> findByDocumentVersionIdAndChunkIndexBetween(UUID documentVersionId, int start, int end);

    @Query("select metadata from ChunkMetadataRecord metadata "
            + "where metadata.documentVersionId in :versionIds and metadata.chunkIndex in :chunkIndexes")
    List<ChunkMetadataRecord> findNeighbors(
            @Param("versionIds") List<UUID> versionIds,
            @Param("chunkIndexes") List<Integer> chunkIndexes);

    void deleteByDocumentVersionId(UUID documentVersionId);
}
