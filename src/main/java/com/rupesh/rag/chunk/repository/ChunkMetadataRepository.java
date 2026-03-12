package com.rupesh.rag.chunk.repository;

import com.rupesh.rag.chunk.entity.ChunkMetadataEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ChunkMetadataRepository  extends JpaRepository<ChunkMetadataEntity, UUID>{

    List<ChunkMetadataEntity> findByDocumentId(UUID documentId);

    void deleteByDocumentId(UUID documentId);

    List<ChunkMetadataEntity> findByDocumentIdAndChunkIndexBetween(UUID documentId, int start, int end);

    List<ChunkMetadataEntity> findByChunkIdIn(List<UUID> chunkIds);

}
