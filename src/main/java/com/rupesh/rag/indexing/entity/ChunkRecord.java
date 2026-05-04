package com.rupesh.rag.indexing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(
        name = "chunks",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_chunks_version_ordinal",
                columnNames = {"document_version_id", "chunk_ordinal"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChunkRecord {

    @Id
    private UUID chunkId;

    @Column(nullable = false)
    private UUID documentId;

    @Column(insertable = false, updatable = false, length = 128)
    private String tenantId;

    @Column(nullable = false)
    private UUID documentVersionId;

    @Column(nullable = false)
    private Integer chunkOrdinal;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String content;
}
