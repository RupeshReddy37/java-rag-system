package com.rupesh.rag.ingestion.entity;

import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.model.IngestionStageType;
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

@Entity
@Table(
        name = "ingestion_stage_runs",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_stage_runs_execution_stage",
                columnNames = {"ingestion_job_id", "execution_epoch", "stage"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestionStageRunRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID ingestionJobId;

    @Column(insertable = false, updatable = false, length = 128)
    private String tenantId;

    @Column(insertable = false, updatable = false, nullable = false)
    private Long executionEpoch;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private IngestionStageType stage;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private IngestionJobStatus status;

    @Column(columnDefinition = "TEXT")
    private String message;

    private Long durationMs;

    private OffsetDateTime startedAt;

    private OffsetDateTime completedAt;

    @Version
    @Column(nullable = false)
    private Long rowVersion;

    private OffsetDateTime retentionUntil;
}
