package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.common.exception.ResourceNotFoundException;
import com.rupesh.rag.api.job.dto.IngestionJobResponse;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionStageRunRecordRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class IngestionJobQueryService {

    private final IngestionJobRecordRepository jobRepository;
    private final DocumentRecordRepository documentRepository;
    private final IngestionStageRunRecordRepository stageRepository;

    public IngestionJobResponse get(UUID jobId, String tenantId) {
        IngestionJobRecord job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found: " + jobId));
        DocumentRecord document = documentRepository.findById(job.getDocumentId())
                .orElseThrow(() -> new ResourceNotFoundException("Document not found for job " + jobId));
        if (tenantId != null && !tenantId.isBlank() && !tenantId.equals(document.getTenantId())) {
            throw new AccessDeniedException("Requested tenant does not own the target ingestion job");
        }
        return IngestionJobResponse.builder()
                .jobId(job.getId())
                .documentId(job.getDocumentId())
                .documentVersionId(job.getDocumentVersionId())
                .status(job.getStatus().name())
                .attemptCount(job.getAttemptCount())
                .progressPercent(job.getProgressPercent())
                .failureReason(job.getFailureReason())
                .nextAttemptAt(job.getNextAttemptAt() != null ? job.getNextAttemptAt().toString() : null)
                .stages(stageRepository.findByIngestionJobIdOrderByStartedAtAsc(jobId).stream()
                        .map(stage -> IngestionJobResponse.StageView.builder()
                                .stage(stage.getStage().name())
                                .status(stage.getStatus().name())
                                .message(stage.getMessage())
                                .durationMs(stage.getDurationMs())
                                .build())
                        .toList())
                .build();
    }
}
