package com.rupesh.rag.retrieval.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.retrieval.entity.RetrievalLogRecord;
import com.rupesh.rag.retrieval.model.SourceCitation;
import com.rupesh.rag.retrieval.repository.RetrievalLogRecordRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class EnterpriseRetrievalLogService {

    private final RetrievalLogRecordRepository retrievalLogRepository;
    private final ObjectMapper objectMapper;

    public void log(QueryLogCommand command) {
        retrievalLogRepository.save(RetrievalLogRecord.builder()
                .tenantId(command.tenantId())
                .documentId(command.documentId())
                .documentVersionId(command.documentVersionId())
                .conversationId(command.conversationId())
                .rawQuery(command.rawQuery())
                .rewrittenQuery(command.rewrittenQuery())
                .normalizedQuery(command.normalizedQuery())
                .expandedQuery(command.expandedQuery())
                .denseCandidateCount(command.denseCandidateCount())
                .lexicalCandidateCount(command.lexicalCandidateCount())
                .finalChunkCount(command.finalChunkCount())
                .topK(command.topK())
                .embedMs(command.embedMs())
                .denseSearchMs(command.denseSearchMs())
                .lexicalSearchMs(command.lexicalSearchMs())
                .rerankMs(command.rerankMs())
                .generateMs(command.generateMs())
                .totalMs(command.totalMs())
                .rerankerProvider(command.rerankerProvider())
                .indexAlias(command.indexAlias())
                .success(command.success())
                .failureReason(command.failureReason())
                .accessTagsJson(writeJson(command.accessTags()))
                .appliedFiltersJson(writeJson(command.appliedFilters()))
                .diagnosticsJson(writeJson(command.diagnostics()))
                .citationsJson(writeJson(command.citations()))
                .createdAt(OffsetDateTime.now())
                .build());
    }

    private String writeJson(Object value) {
        try {
            if (value == null) {
                return objectMapper.writeValueAsString(List.of());
            }
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize retrieval log json", ex);
        }
    }

    @Builder
    public record QueryLogCommand(
            String tenantId,
            UUID documentId,
            UUID documentVersionId,
            UUID conversationId,
            String rawQuery,
            String rewrittenQuery,
            String normalizedQuery,
            String expandedQuery,
            int denseCandidateCount,
            int lexicalCandidateCount,
            int finalChunkCount,
            int topK,
            long embedMs,
            long denseSearchMs,
            long lexicalSearchMs,
            long rerankMs,
            long generateMs,
            long totalMs,
            String rerankerProvider,
            String indexAlias,
            boolean success,
            String failureReason,
            List<String> accessTags,
            Map<String, Object> appliedFilters,
            Map<String, Object> diagnostics,
            List<SourceCitation> citations) {
    }
}
