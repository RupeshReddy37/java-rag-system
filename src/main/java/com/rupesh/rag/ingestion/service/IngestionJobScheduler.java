package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class IngestionJobScheduler {

    private final IngestionJobRecordRepository jobRepository;
    private final IngestionJobRecoveryService ingestionJobRecoveryService;
    private final IngestionPipelineOrchestrator ingestionPipelineOrchestrator;

    @Scheduled(
            fixedDelayString = "${enterprise.rag.ingestion.poll-interval-ms:5000}",
            initialDelayString = "${enterprise.rag.ingestion.poll-interval-ms:5000}")
    public void dispatchEligibleJobs() {
        ingestionJobRecoveryService.recoverStaleRunningJobs();
        OffsetDateTime now = OffsetDateTime.now();
        jobRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        List.of(IngestionJobStatus.QUEUED, IngestionJobStatus.RETRYING),
                        now)
                .forEach(job -> ingestionPipelineOrchestrator.submit(job.getId()));
    }
}
