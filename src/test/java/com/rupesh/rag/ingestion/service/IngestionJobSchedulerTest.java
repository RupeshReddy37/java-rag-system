package com.rupesh.rag.ingestion.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class IngestionJobSchedulerTest {

    @Test
    void dispatchEligibleJobsRecoversStaleRunningJobsBeforeSubmittingEligibleQueue() {
        IngestionJobRecordRepository jobRepository = org.mockito.Mockito.mock(IngestionJobRecordRepository.class);
        IngestionJobRecoveryService recoveryService = org.mockito.Mockito.mock(IngestionJobRecoveryService.class);
        IngestionPipelineOrchestrator orchestrator = org.mockito.Mockito.mock(IngestionPipelineOrchestrator.class);
        IngestionJobScheduler scheduler = new IngestionJobScheduler(jobRepository, recoveryService, orchestrator);

        IngestionJobRecord queuedJob = IngestionJobRecord.builder()
                .id(UUID.randomUUID())
                .status(IngestionJobStatus.QUEUED)
                .nextAttemptAt(OffsetDateTime.now().minusSeconds(1))
                .build();
        when(jobRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(any(), any()))
                .thenReturn(List.of(queuedJob));

        scheduler.dispatchEligibleJobs();

        InOrder inOrder = inOrder(recoveryService, jobRepository, orchestrator);
        inOrder.verify(recoveryService).recoverStaleRunningJobs();
        inOrder.verify(jobRepository).findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(any(), any());
        inOrder.verify(orchestrator).submit(queuedJob.getId());
        verify(recoveryService).recoverStaleRunningJobs();
    }
}
