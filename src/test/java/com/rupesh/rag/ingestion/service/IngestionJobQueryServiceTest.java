package com.rupesh.rag.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.entity.IngestionStageRunRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.model.IngestionStageType;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionStageRunRecordRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class IngestionJobQueryServiceTest {

    @Test
    void returnsJobWhenTenantOwnsDocument() {
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        IngestionStageRunRecordRepository stageRepository = mock(IngestionStageRunRecordRepository.class);
        IngestionJobQueryService service = new IngestionJobQueryService(jobRepository, documentRepository, stageRepository);

        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        when(jobRepository.findById(jobId)).thenReturn(Optional.of(IngestionJobRecord.builder()
                .id(jobId)
                .documentId(documentId)
                .documentVersionId(versionId)
                .jobType("UPLOAD")
                .status(IngestionJobStatus.COMPLETED)
                .attemptCount(1)
                .progressPercent(100)
                .createdAt(OffsetDateTime.now())
                .build()));
        when(documentRepository.findById(documentId)).thenReturn(Optional.of(DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("storage")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .build()));
        when(stageRepository.findByIngestionJobIdOrderByStartedAtAsc(jobId)).thenReturn(List.of(
                IngestionStageRunRecord.builder()
                        .ingestionJobId(jobId)
                        .stage(IngestionStageType.PARSING)
                        .status(IngestionJobStatus.COMPLETED)
                        .message("ok")
                        .durationMs(10L)
                        .build()));

        var response = service.get(jobId, "tenant-a");

        assertThat(response.getJobId()).isEqualTo(jobId);
        assertThat(response.getDocumentId()).isEqualTo(documentId);
        assertThat(response.getStatus()).isEqualTo("COMPLETED");
        assertThat(response.getStages()).hasSize(1);
        assertThat(response.getStages().getFirst().getStage()).isEqualTo("PARSING");
    }

    @Test
    void rejectsCrossTenantJobRead() {
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        IngestionStageRunRecordRepository stageRepository = mock(IngestionStageRunRecordRepository.class);
        IngestionJobQueryService service = new IngestionJobQueryService(jobRepository, documentRepository, stageRepository);

        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        when(jobRepository.findById(jobId)).thenReturn(Optional.of(IngestionJobRecord.builder()
                .id(jobId)
                .documentId(documentId)
                .documentVersionId(versionId)
                .jobType("UPLOAD")
                .status(IngestionJobStatus.RUNNING)
                .attemptCount(1)
                .progressPercent(40)
                .createdAt(OffsetDateTime.now())
                .build()));
        when(documentRepository.findById(documentId)).thenReturn(Optional.of(DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("storage")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.PROCESSING)
                .build()));

        assertThatThrownBy(() -> service.get(jobId, "tenant-b"))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("tenant");
    }
}
