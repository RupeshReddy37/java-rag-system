package com.rupesh.rag.ingestion.entity;

import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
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
        name = "document_versions",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_document_version",
                columnNames = {"document_id", "version_number"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentVersionRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID documentId;

    @Column(insertable = false, updatable = false, length = 128)
    private String tenantId;

    @Column(nullable = false)
    private Integer versionNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DocumentVersionStatus status;

    @Column(nullable = false, length = 128)
    private String parserVersion;

    @Column(nullable = false, length = 128)
    private String embeddingModel;

    @Column(nullable = false, length = 128)
    private String indexAlias;

    private String languageCode;

    private Integer pageCount;

    private Integer totalChunks;

    private OffsetDateTime createdAt;

    private OffsetDateTime activatedAt;

    @Version
    @Column(nullable = false)
    private Long rowVersion;

    private OffsetDateTime retiredAt;

    private OffsetDateTime retentionUntil;

    private OffsetDateTime deletedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String metadataJson;
}
