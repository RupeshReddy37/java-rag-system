package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.OffsetDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnExpression("'${enterprise.rag.runtime.role:COMBINED}'.toUpperCase() != 'API'")
public class IngestionJobScheduler {

    private final IngestionJobRecordRepository jobRepository;
    private final IngestionJobRecoveryService ingestionJobRecoveryService;
    private final IngestionPipelineOrchestrator ingestionPipelineOrchestrator;
    private final EnterpriseRagProperties properties;

    @Scheduled(
            fixedDelayString = "${enterprise.rag.ingestion.poll-interval-ms:5000}",
            initialDelayString = "${enterprise.rag.ingestion.poll-interval-ms:5000}")
    public void dispatchEligibleJobs() {
        ingestionJobRecoveryService.recoverStaleRunningJobs();
        OffsetDateTime now = OffsetDateTime.now();
        int dispatchBatchSize = Math.max(1, Math.min(100, properties.getIngestion().getDispatchBatchSize()));
        int leaseDurationSeconds = Math.max(1, properties.getIngestion().getLeaseDurationSeconds());
        String workerId = properties.getIngestion().getWorkerId();
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalStateException("enterprise.rag.ingestion.worker-id must not be blank");
        }
        jobRepository.claimNextJobs(workerId, now, now.plusSeconds(leaseDurationSeconds), dispatchBatchSize)
                .forEach(ingestionPipelineOrchestrator::submitClaimed);
    }
}
