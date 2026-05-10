package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class IngestionLeaseService {

    private final IngestionJobRecordRepository jobRepository;
    private final EnterpriseRagProperties properties;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(UUID jobId) {
        OffsetDateTime now = OffsetDateTime.now();
        String workerId = properties.getIngestion().getWorkerId();
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalStateException("enterprise.rag.ingestion.worker-id must not be blank");
        }
        return jobRepository.claimJob(
                        jobId,
                        IngestionJobStatus.RUNNING,
                        List.of(IngestionJobStatus.QUEUED, IngestionJobStatus.RETRYING),
                        now,
                        now,
                        workerId,
                        now.plusSeconds(Math.max(1, properties.getIngestion().getLeaseDurationSeconds())))
                == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean renew(IngestionJobRecord job, Integer progressPercent) {
        if (job.getLeaseOwner() == null || job.getLeaseOwner().isBlank() || job.getExecutionEpoch() == null) {
            return false;
        }
        OffsetDateTime now = OffsetDateTime.now();
        return jobRepository.renewLease(
                        job.getId(),
                        IngestionJobStatus.RUNNING,
                        job.getLeaseOwner(),
                        job.getExecutionEpoch(),
                        now,
                        now.plusSeconds(Math.max(1, properties.getIngestion().getLeaseDurationSeconds())),
                        progressPercent)
                == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public boolean isActive(IngestionJobRecord job) {
        if (job.getLeaseOwner() == null || job.getLeaseOwner().isBlank() || job.getExecutionEpoch() == null) {
            return false;
        }
        return jobRepository.hasActiveLease(
                job.getId(),
                IngestionJobStatus.RUNNING,
                job.getLeaseOwner(),
                job.getExecutionEpoch(),
                OffsetDateTime.now());
    }
}
