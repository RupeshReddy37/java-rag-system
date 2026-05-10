package com.rupesh.rag.ingestion.service;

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
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.service.PlatformMetricsRecorder;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class IngestionJobRecoveryService {

    private final IngestionJobRecordRepository jobRepository;
    private final DocumentRecordRepository documentRepository;
    private final DocumentVersionRecordRepository versionRepository;
    private final EnterpriseRagProperties properties;
    private final AuditEventService auditEventService;
    private final PlatformMetricsRecorder metricsRecorder;

    @Transactional
    public int recoverStaleRunningJobs() {
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime cutoff = now.minusSeconds(Math.max(1, properties.getIngestion().getRunningTimeoutSeconds()));
        List<IngestionJobRecord> staleJobs = jobRepository.findExpiredRunningJobs(
                IngestionJobStatus.RUNNING,
                now,
                cutoff,
                PageRequest.of(0, 20));
        staleJobs.forEach(job -> recover(job, now, cutoff));
        return staleJobs.size();
    }

    private void recover(IngestionJobRecord job, OffsetDateTime now, OffsetDateTime cutoff) {
        DocumentRecord document = documentRepository.findById(job.getDocumentId())
                .orElseThrow(() -> new IllegalStateException("Document not found for stale job " + job.getId()));
        DocumentVersionRecord version = versionRepository.findById(job.getDocumentVersionId())
                .orElseThrow(() -> new IllegalStateException("Document version not found for stale job " + job.getId()));
        DocumentVersionRecord servingVersion = servingVersion(document, version);
        String reason = "Recovered stale ingestion job after exceeding running timeout at " + cutoff;

        if (job.getAttemptCount() >= properties.getIngestion().getMaxRetries()) {
            job.setStatus(IngestionJobStatus.FAILED);
            job.setCompletedAt(now);
            job.setNextAttemptAt(null);
            job.setFailureReason(reason);
            releaseLease(job);
            version.setStatus(DocumentVersionStatus.FAILED);
            document.setStatus(servingVersion == null ? DocumentLifecycleStatus.FAILED : DocumentLifecycleStatus.READY);
            metricsRecorder.recordIngestionJob(job.getJobType(), job.getStatus().name(), job.getAttemptCount());
            auditEventService.record(
                    "INGESTION_STALE_JOB_FAILED",
                    document.getTenantId(),
                    document.getId(),
                    version.getId(),
                    java.util.Map.of(
                            "jobId", job.getId(),
                            "attemptCount", job.getAttemptCount(),
                            "startedAt", stringify(job.getStartedAt()),
                            "recoveredAt", stringify(now),
                            "reason", reason));
            return;
        }

        job.setStatus(IngestionJobStatus.RETRYING);
        job.setProgressPercent(0);
        job.setCompletedAt(null);
        job.setNextAttemptAt(now);
        job.setFailureReason(reason);
        releaseLease(job);
        version.setStatus(DocumentVersionStatus.PENDING);
        document.setStatus(servingVersion == null ? DocumentLifecycleStatus.PROCESSING : DocumentLifecycleStatus.READY);
        metricsRecorder.recordIngestionJob(job.getJobType(), job.getStatus().name(), job.getAttemptCount());
        auditEventService.record(
                "INGESTION_STALE_JOB_RECOVERED",
                document.getTenantId(),
                document.getId(),
                version.getId(),
                java.util.Map.of(
                        "jobId", job.getId(),
                        "attemptCount", job.getAttemptCount(),
                        "startedAt", stringify(job.getStartedAt()),
                        "recoveredAt", stringify(now),
                        "nextAttemptAt", stringify(job.getNextAttemptAt()),
                        "reason", reason));
    }

    private void releaseLease(IngestionJobRecord job) {
        job.setLeaseOwner(null);
        job.setLeaseExpiresAt(null);
        job.setHeartbeatAt(null);
    }

    private DocumentVersionRecord servingVersion(DocumentRecord document, DocumentVersionRecord buildingVersion) {
        UUID activeVersionId = document.getActiveVersionId();
        if (activeVersionId == null || activeVersionId.equals(buildingVersion.getId())) {
            return null;
        }
        return versionRepository.findById(activeVersionId)
                .filter(version -> version.getDocumentId().equals(document.getId()))
                .filter(version -> version.getStatus() == DocumentVersionStatus.READY)
                .orElse(null);
    }

    private String stringify(OffsetDateTime value) {
        return value == null ? null : value.toString();
    }
}
