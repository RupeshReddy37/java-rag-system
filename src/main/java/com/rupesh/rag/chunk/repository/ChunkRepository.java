package com.rupesh.rag.chunk.repository;

import com.rupesh.rag.chunk.entity.ChunkEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ChunkRepository extends JpaRepository<ChunkEntity, UUID> {

    List<ChunkEntity> findByDocumentId(UUID documentId);

    void deleteByDocumentId(UUID documentId);

    @Query("SELECT c FROM ChunkEntity c WHERE LOWER(c.content) LIKE LOWER(CONCAT('%', :term, '%'))")
    List<ChunkEntity> findByContentContainingIgnoreCase(@Param("term") String term);
}
