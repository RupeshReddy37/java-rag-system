package com.rupesh.rag.ingestion.entity;

import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "ingestion_jobs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestionJobRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID documentId;

    @Column(insertable = false, updatable = false, length = 128)
    private String tenantId;

    @Column(nullable = false)
    private UUID documentVersionId;

    @Column(nullable = false, length = 64)
    private String jobType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private IngestionJobStatus status;

    @Column(nullable = false)
    private Integer attemptCount;

    @Column(nullable = false)
    private Integer progressPercent;

    @Column(columnDefinition = "TEXT")
    private String failureReason;

    private OffsetDateTime createdAt;

    private OffsetDateTime startedAt;

    private OffsetDateTime completedAt;

    private OffsetDateTime nextAttemptAt;

    @Version
    @Column(nullable = false)
    private Long rowVersion;

    @Column(length = 256)
    private String leaseOwner;

    private OffsetDateTime leaseExpiresAt;

    private OffsetDateTime heartbeatAt;

    @Builder.Default
    @Column(nullable = false)
    private Long executionEpoch = 0L;

    @Column(length = 128)
    private String failureCode;

    private OffsetDateTime retentionUntil;

    private OffsetDateTime deletedAt;
}
