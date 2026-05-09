package com.rupesh.rag.ingestion.entity;

import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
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
        name = "documents",
        uniqueConstraints = @UniqueConstraint(name = "uq_documents_tenant_hash", columnNames = {"tenant_id", "sha256_hash"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 128)
    private String tenantId;

    @Column(nullable = false)
    private String fileName;

    @Column(name = "sha256_hash", nullable = false, length = 128)
    private String sha256Hash;

    @Column(nullable = false)
    private String storagePath;

    @Column(nullable = false)
    private Long fileSize;

    @Column(nullable = false)
    private String mimeType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DocumentLifecycleStatus status;

    @Column(nullable = false)
    private Integer activeVersion;

    private UUID activeVersionId;

    private OffsetDateTime uploadedAt;

    private OffsetDateTime processedAt;

    @Version
    @Column(nullable = false)
    private Long rowVersion;

    private OffsetDateTime retentionUntil;

    private OffsetDateTime deletionRequestedAt;

    @Column(length = 256)
    private String purgeLeaseOwner;

    private OffsetDateTime purgeLeaseExpiresAt;

    private OffsetDateTime deletedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String accessTagsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String sourceMetadataJson;
}
