package com.rupesh.rag.indexing.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(
        name = "embeddings_manifest",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_embeddings_manifest_version",
                columnNames = "document_version_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmbeddingManifestRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID documentId;

    @Column(insertable = false, updatable = false, length = 128)
    private String tenantId;

    @Column(nullable = false)
    private UUID documentVersionId;

    @Column(nullable = false, length = 128)
    private String embeddingProvider;

    @Column(nullable = false, length = 128)
    private String embeddingModel;

    @Column(nullable = false)
    private Integer dimensions;

    @Column(nullable = false)
    private Integer chunkCount;

    @Column(nullable = false, length = 128)
    private String indexAlias;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String metadataJson;

    private OffsetDateTime createdAt;

    private OffsetDateTime retentionUntil;

    private OffsetDateTime deletedAt;
}
