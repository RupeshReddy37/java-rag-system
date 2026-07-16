package com.rupesh.rag.indexing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "chunk_metadata")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChunkMetadataRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID documentId;

    @Column(nullable = false)
    private UUID documentVersionId;

    @Column(nullable = false)
    private UUID chunkId;

    @Column(nullable = false)
    private Integer chunkIndex;

    private Integer pageNumber;

    @Column(columnDefinition = "TEXT")
    private String sectionTitle;

    @Column(columnDefinition = "TEXT")
    private String subsectionTitle;

    @Column(columnDefinition = "TEXT")
    private String sectionPath;

    @Column(length = 64)
    private String contentKind;

    @Column(nullable = false)
    private Integer tokenCount;

    @Column(nullable = false, length = 128)
    private String documentHash;

    @Column(nullable = false, length = 128)
    private String embeddingModel;

    @Column(nullable = false, length = 128)
    private String indexAlias;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String metadataJson;
}
