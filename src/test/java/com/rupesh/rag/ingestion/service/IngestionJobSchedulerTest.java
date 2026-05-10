package com.rupesh.rag.ingestion.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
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
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getIngestion().setWorkerId("worker-test");
        properties.getIngestion().setLeaseDurationSeconds(120);
        properties.getIngestion().setDispatchBatchSize(10);
        IngestionJobScheduler scheduler = new IngestionJobScheduler(jobRepository, recoveryService, orchestrator, properties);

        UUID queuedJobId = UUID.randomUUID();
        when(jobRepository.claimNextJobs(eq("worker-test"), any(), any(), eq(10)))
                .thenReturn(List.of(queuedJobId));

        scheduler.dispatchEligibleJobs();

        InOrder inOrder = inOrder(recoveryService, jobRepository, orchestrator);
        inOrder.verify(recoveryService).recoverStaleRunningJobs();
        inOrder.verify(jobRepository).claimNextJobs(eq("worker-test"), any(), any(), eq(10));
        inOrder.verify(orchestrator).submitClaimed(queuedJobId);
        verify(recoveryService).recoverStaleRunningJobs();
    }
}
