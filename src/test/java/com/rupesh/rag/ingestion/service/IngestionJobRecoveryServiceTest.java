package com.rupesh.rag.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.entity.AuditEventRecord;
import com.rupesh.rag.platform.repository.AuditEventRecordRepository;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.service.PlatformMetricsRecorder;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class IngestionJobRecoveryServiceTest {

    @Test
    void recoverStaleRunningJobsReturnsJobToRetryQueueAndRepairsDocumentState() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getIngestion().setMaxRetries(3);
        properties.getIngestion().setRunningTimeoutSeconds(60);

        IngestionJobRecordRepository jobRepository = org.mockito.Mockito.mock(IngestionJobRecordRepository.class);
        DocumentRecordRepository documentRepository = org.mockito.Mockito.mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = org.mockito.Mockito.mock(DocumentVersionRecordRepository.class);
        AuditEventRecordRepository auditRepository = org.mockito.Mockito.mock(AuditEventRecordRepository.class);
        AuditEventService auditEventService = new AuditEventService(auditRepository, new ObjectMapper());
        PlatformMetricsRecorder metricsRecorder = new PlatformMetricsRecorder(new SimpleMeterRegistry());
        IngestionJobRecoveryService service = new IngestionJobRecoveryService(
                jobRepository,
                documentRepository,
                versionRepository,
                properties,
                auditEventService,
                metricsRecorder);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID activeVersionId = UUID.randomUUID();
        IngestionJobRecord job = IngestionJobRecord.builder()
                .id(UUID.randomUUID())
                .documentId(documentId)
                .documentVersionId(versionId)
                .jobType("UPLOAD")
                .status(IngestionJobStatus.RUNNING)
                .attemptCount(1)
                .progressPercent(60)
                .startedAt(OffsetDateTime.now().minusMinutes(10))
                .leaseOwner("dead-worker")
                .leaseExpiresAt(OffsetDateTime.now().minusMinutes(1))
                .heartbeatAt(OffsetDateTime.now().minusMinutes(2))
                .build();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .status(DocumentLifecycleStatus.PROCESSING)
                .activeVersionId(activeVersionId)
                .build();
        DocumentVersionRecord buildingVersion = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .status(DocumentVersionStatus.PROCESSING)
                .build();
        DocumentVersionRecord servingVersion = DocumentVersionRecord.builder()
                .id(activeVersionId)
                .documentId(documentId)
                .status(DocumentVersionStatus.READY)
                .build();

        when(jobRepository.findExpiredRunningJobs(any(), any(), any(), any()))
                .thenReturn(List.of(job));
        when(documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(buildingVersion));
        when(versionRepository.findById(activeVersionId)).thenReturn(Optional.of(servingVersion));

        int recovered = service.recoverStaleRunningJobs();

        assertThat(recovered).isEqualTo(1);
        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.RETRYING);
        assertThat(job.getNextAttemptAt()).isNotNull();
        assertThat(job.getFailureReason()).contains("Recovered stale ingestion job");
        assertThat(job.getLeaseOwner()).isNull();
        assertThat(job.getLeaseExpiresAt()).isNull();
        assertThat(job.getHeartbeatAt()).isNull();
        assertThat(buildingVersion.getStatus()).isEqualTo(DocumentVersionStatus.PENDING);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.READY);

        ArgumentCaptor<AuditEventRecord> auditCaptor = ArgumentCaptor.forClass(AuditEventRecord.class);
        verify(auditRepository).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getEventType()).isEqualTo("INGESTION_STALE_JOB_RECOVERED");
    }

    @Test
    void recoverStaleRunningJobsFailsJobWhenAttemptsAlreadyExhausted() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getIngestion().setMaxRetries(2);
        properties.getIngestion().setRunningTimeoutSeconds(60);

        IngestionJobRecordRepository jobRepository = org.mockito.Mockito.mock(IngestionJobRecordRepository.class);
        DocumentRecordRepository documentRepository = org.mockito.Mockito.mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = org.mockito.Mockito.mock(DocumentVersionRecordRepository.class);
        AuditEventRecordRepository auditRepository = org.mockito.Mockito.mock(AuditEventRecordRepository.class);
        AuditEventService auditEventService = new AuditEventService(auditRepository, new ObjectMapper());
        PlatformMetricsRecorder metricsRecorder = new PlatformMetricsRecorder(new SimpleMeterRegistry());
        IngestionJobRecoveryService service = new IngestionJobRecoveryService(
                jobRepository,
                documentRepository,
                versionRepository,
                properties,
                auditEventService,
                metricsRecorder);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        IngestionJobRecord job = IngestionJobRecord.builder()
                .id(UUID.randomUUID())
                .documentId(documentId)
                .documentVersionId(versionId)
                .jobType("UPLOAD")
                .status(IngestionJobStatus.RUNNING)
                .attemptCount(2)
                .progressPercent(80)
                .startedAt(OffsetDateTime.now().minusMinutes(10))
                .leaseOwner("dead-worker")
                .leaseExpiresAt(OffsetDateTime.now().minusMinutes(1))
                .heartbeatAt(OffsetDateTime.now().minusMinutes(2))
                .build();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .status(DocumentLifecycleStatus.PROCESSING)
                .build();
        DocumentVersionRecord buildingVersion = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .status(DocumentVersionStatus.PROCESSING)
                .build();

        when(jobRepository.findExpiredRunningJobs(any(), any(), any(), any()))
                .thenReturn(List.of(job));
        when(documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(versionRepository.findById(versionId)).thenReturn(Optional.of(buildingVersion));

        int recovered = service.recoverStaleRunningJobs();

        assertThat(recovered).isEqualTo(1);
        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.FAILED);
        assertThat(job.getCompletedAt()).isNotNull();
        assertThat(job.getNextAttemptAt()).isNull();
        assertThat(job.getLeaseOwner()).isNull();
        assertThat(job.getLeaseExpiresAt()).isNull();
        assertThat(job.getHeartbeatAt()).isNull();
        assertThat(buildingVersion.getStatus()).isEqualTo(DocumentVersionStatus.FAILED);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.FAILED);

        ArgumentCaptor<AuditEventRecord> auditCaptor = ArgumentCaptor.forClass(AuditEventRecord.class);
        verify(auditRepository).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getEventType()).isEqualTo("INGESTION_STALE_JOB_FAILED");
    }
}
