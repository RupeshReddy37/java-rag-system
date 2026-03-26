package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.common.exception.ResourceNotFoundException;
import com.rupesh.rag.api.query.dto.QueryRequest;
import com.rupesh.rag.api.query.dto.QueryResponse;
import com.rupesh.rag.conversation.model.ChatMessage;
import com.rupesh.rag.conversation.service.ConversationLedgerService;
import com.rupesh.rag.generation.spi.AnswerGenerator;
import com.rupesh.rag.indexing.repository.ChunkRecordRepository;
import com.rupesh.rag.indexing.repository.ChunkMetadataRecordRepository;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.indexing.service.EmbeddingProviderRegistry;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.service.PlatformMetricsRecorder;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import com.rupesh.rag.retrieval.model.SourceCitation;
import com.rupesh.rag.retrieval.spi.LexicalRetriever;
import com.rupesh.rag.retrieval.spi.Reranker;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StopWatch;

@Service
@RequiredArgsConstructor
public class EnterpriseQueryService {

    private final DocumentRecordRepository documentRepository;
    private final DocumentVersionRecordRepository versionRepository;
    private final EmbeddingProviderRegistry embeddingProviderRegistry;
    private final VectorIndex vectorIndex;
    private final LexicalRetriever lexicalRetriever;
    private final RerankerRegistry rerankerRegistry;
    private final EnterpriseQueryPreprocessor queryPreprocessor;
    private final EnterpriseQueryExpansionService queryExpansionService;
    private final EnterpriseConversationQueryRewriter conversationQueryRewriter;
    private final EnterpriseContextBudgetService contextBudgetService;
    private final EnterprisePromptBuilder promptBuilder;
    private final AnswerGenerator answerGenerator;
    private final ChunkMetadataRecordRepository chunkMetadataRepository;
    private final ChunkRecordRepository chunkRecordRepository;
    private final ConversationLedgerService conversationLedgerService;
    private final EnterpriseRagProperties properties;
    private final EnterpriseRetrievalLogService retrievalLogService;
    private final AuditEventService auditEventService;
    private final PlatformMetricsRecorder metricsRecorder;

    public QueryResponse query(QueryRequest request) {
        StopWatch queryTimer = new StopWatch();
        queryTimer.start();
        DocumentRecord document = resolveDocument(request);
        DocumentVersionRecord version = resolveVersion(document, request.getDocumentVersionId());
        String tenantId = request.getTenantId() == null || request.getTenantId().isBlank()
                ? document.getTenantId()
                : request.getTenantId();
        if (!tenantId.equals(document.getTenantId())) {
            throw new AccessDeniedException("Requested tenant does not own the target document");
        }
        List<String> aclTags = aclTags(tenantId, request.getAccessTags());
        List<ChatMessage> conversationHistory = List.of();
        String rewrittenQuery = null;
        String normalizedQuery = null;
        String retrievalQuery = null;
        Map<String, Object> denseFilters = denseFilters(tenantId, version, aclTags);
        List<RetrievedChunk> dense = List.of();
        List<RetrievedChunk> lexical = List.of();
        List<RetrievedChunk> finalChunks = List.of();
        EnterpriseContextBudgetService.TrimResult trimmed = new EnterpriseContextBudgetService.TrimResult(List.of(), 0);
        StopWatch embedTimer = new StopWatch();
        StopWatch denseSearchTimer = new StopWatch();
        StopWatch lexicalSearchTimer = new StopWatch();
        StopWatch rerankTimer = new StopWatch();
        StopWatch generationTimer = new StopWatch();
        String rerankerProvider = "unresolved";

        try {
            conversationHistory = conversationLedgerService.read(request.getConversationId(), tenantId);
            rewrittenQuery = conversationQueryRewriter.rewrite(request.getQuery(), conversationHistory);
            normalizedQuery = queryPreprocessor.preprocess(rewrittenQuery);
            String expandedQuery = queryExpansionService.expand(normalizedQuery);
            retrievalQuery = expandedQuery == null || expandedQuery.isBlank() ? normalizedQuery : expandedQuery;

            int denseTopK = request.getTopK() != null ? request.getTopK() : properties.getRetrieval().getDenseTopK();
            int lexicalTopK = request.getLexicalTopK() != null ? request.getLexicalTopK() : properties.getRetrieval().getLexicalTopK();
            embedTimer.start();
            List<Float> queryEmbedding = embeddingProviderRegistry.defaultProvider().embed(retrievalQuery);
            embedTimer.stop();

            denseSearchTimer.start();
            dense = vectorIndex.search(
                    version.getIndexAlias(),
                    queryEmbedding,
                    denseTopK,
                    denseFilters);
            denseSearchTimer.stop();

            lexicalSearchTimer.start();
            lexical = lexicalRetriever.search(
                    tenantId,
                    version.getId(),
                    version.getLanguageCode(),
                    retrievalQuery,
                    lexicalTopK,
                    aclTags);
            lexicalSearchTimer.stop();

            List<RetrievedChunk> merged = merge(dense, lexical, properties.getRetrieval().getFinalTopK() * 2);
            Reranker reranker = rerankerRegistry.defaultReranker();
            rerankerProvider = reranker.providerId();
            rerankTimer.start();
            List<RetrievedChunk> reranked = reranker.rerank(retrievalQuery, merged, properties.getRetrieval().getFinalTopK());
            rerankTimer.stop();
            List<RetrievedChunk> expandedChunks = neighborExpand(version.getId(), reranked);
            trimmed = contextBudgetService.trimToBudget(expandedChunks);
            finalChunks = trimmed.chunks();

            String prompt = promptBuilder.build(request.getQuery(), finalChunks, conversationHistory);
            generationTimer.start();
            String answer = answerGenerator.generate(request.getQuery(), prompt, List.of());
            generationTimer.stop();
            UUID conversationId = conversationLedgerService.append(request.getConversationId(), tenantId, request.getQuery(), answer);
            Map<String, Object> diagnostics = diagnostics(
                    dense,
                    lexical,
                    conversationHistory,
                    rewrittenQuery,
                    normalizedQuery,
                    retrievalQuery,
                    finalChunks,
                    trimmed,
                    rerankerProvider,
                    embedTimer,
                    denseSearchTimer,
                    lexicalSearchTimer,
                    rerankTimer,
                    generationTimer,
                    version,
                    denseFilters);

            Map<String, Object> auditPayload = new LinkedHashMap<>(diagnostics);
            auditPayload.put("conversationId", conversationId);
            auditEventService.record(
                    "QUERY_EXECUTED",
                    tenantId,
                    document.getId(),
                    version.getId(),
                    auditPayload);
            stopIfRunning(queryTimer);
            metricsRecorder.recordQuery(
                    rerankerProvider,
                    "COMPLETED",
                    java.time.Duration.ofMillis(queryTimer.getTotalTimeMillis()),
                    dense.size(),
                    lexical.size(),
                    finalChunks.size());

            List<SourceCitation> citations = finalChunks.stream().map(this::toCitation).toList();
            retrievalLogService.log(EnterpriseRetrievalLogService.QueryLogCommand.builder()
                    .tenantId(tenantId)
                    .documentId(document.getId())
                    .documentVersionId(version.getId())
                    .conversationId(conversationId)
                    .rawQuery(request.getQuery())
                    .rewrittenQuery(rewrittenQuery)
                    .normalizedQuery(normalizedQuery)
                    .expandedQuery(retrievalQuery)
                    .denseCandidateCount(dense.size())
                    .lexicalCandidateCount(lexical.size())
                    .finalChunkCount(finalChunks.size())
                    .topK(properties.getRetrieval().getFinalTopK())
                    .embedMs(embedTimer.getTotalTimeMillis())
                    .denseSearchMs(denseSearchTimer.getTotalTimeMillis())
                    .lexicalSearchMs(lexicalSearchTimer.getTotalTimeMillis())
                    .rerankMs(rerankTimer.getTotalTimeMillis())
                    .generateMs(generationTimer.getTotalTimeMillis())
                    .totalMs(queryTimer.getTotalTimeMillis())
                    .rerankerProvider(rerankerProvider)
                    .indexAlias(version.getIndexAlias())
                    .success(true)
                    .failureReason(null)
                    .accessTags(aclTags)
                    .appliedFilters(denseFilters)
                    .diagnostics(diagnostics)
                    .citations(citations)
                    .build());

            return QueryResponse.builder()
                    .conversationId(conversationId)
                    .answer(answer)
                    .citations(citations)
                    .activeVersionId(version.getId())
                    .activeIndexVersion(version.getIndexAlias())
                    .diagnostics(diagnostics)
                    .build();
        } catch (Exception ex) {
            stopIfRunning(queryTimer);
            Map<String, Object> failureDiagnostics = diagnostics(
                    dense,
                    lexical,
                    conversationHistory,
                    rewrittenQuery,
                    normalizedQuery,
                    retrievalQuery,
                    finalChunks,
                    trimmed,
                    rerankerProvider,
                    embedTimer,
                    denseSearchTimer,
                    lexicalSearchTimer,
                    rerankTimer,
                    generationTimer,
                    version,
                    denseFilters);
            failureDiagnostics.put("error", ex.getMessage());
            retrievalLogService.log(EnterpriseRetrievalLogService.QueryLogCommand.builder()
                    .tenantId(tenantId)
                    .documentId(document.getId())
                    .documentVersionId(version.getId())
                    .conversationId(request.getConversationId())
                    .rawQuery(request.getQuery())
                    .rewrittenQuery(rewrittenQuery)
                    .normalizedQuery(normalizedQuery)
                    .expandedQuery(retrievalQuery)
                    .denseCandidateCount(dense.size())
                    .lexicalCandidateCount(lexical.size())
                    .finalChunkCount(finalChunks.size())
                    .topK(properties.getRetrieval().getFinalTopK())
                    .embedMs(embedTimer.getTotalTimeMillis())
                    .denseSearchMs(denseSearchTimer.getTotalTimeMillis())
                    .lexicalSearchMs(lexicalSearchTimer.getTotalTimeMillis())
                    .rerankMs(rerankTimer.getTotalTimeMillis())
                    .generateMs(generationTimer.getTotalTimeMillis())
                    .totalMs(queryTimer.getTotalTimeMillis())
                    .rerankerProvider(rerankerProvider)
                    .indexAlias(version.getIndexAlias())
                    .success(false)
                    .failureReason(ex.getMessage())
                    .accessTags(aclTags)
                    .appliedFilters(denseFilters)
                    .diagnostics(failureDiagnostics)
                    .citations(List.of())
                    .build());
            auditEventService.record(
                    "QUERY_FAILED",
                    tenantId,
                    document.getId(),
                    version.getId(),
                    failureDiagnostics);
            metricsRecorder.recordQuery(
                    rerankerProvider,
                    "FAILED",
                    java.time.Duration.ofMillis(queryTimer.getTotalTimeMillis()),
                    dense.size(),
                    lexical.size(),
                    finalChunks.size());
            throw ex;
        }
    }

    private Map<String, Object> diagnostics(
            List<RetrievedChunk> dense,
            List<RetrievedChunk> lexical,
            List<ChatMessage> conversationHistory,
            String rewrittenQuery,
            String normalizedQuery,
            String retrievalQuery,
            List<RetrievedChunk> finalChunks,
            EnterpriseContextBudgetService.TrimResult trimmed,
            String rerankerProvider,
            StopWatch embedTimer,
            StopWatch denseSearchTimer,
            StopWatch lexicalSearchTimer,
            StopWatch rerankTimer,
            StopWatch generationTimer,
            DocumentVersionRecord version,
            Map<String, Object> denseFilters) {
        Map<String, Object> diagnostics = new LinkedHashMap<>();
        diagnostics.put("denseCandidateCount", dense.size());
        diagnostics.put("lexicalCandidateCount", lexical.size());
        diagnostics.put("conversationHistorySize", conversationHistory.size());
        diagnostics.put("rewrittenQuery", rewrittenQuery);
        diagnostics.put("normalizedQuery", normalizedQuery);
        diagnostics.put("expandedQuery", retrievalQuery);
        diagnostics.put("finalChunkCount", finalChunks.size());
        diagnostics.put("contextTokenCount", trimmed.tokenCount());
        diagnostics.put("rerankerProvider", rerankerProvider);
        diagnostics.put("embedMs", elapsed(embedTimer));
        diagnostics.put("denseSearchMs", elapsed(denseSearchTimer));
        diagnostics.put("lexicalSearchMs", elapsed(lexicalSearchTimer));
        diagnostics.put("rerankMs", elapsed(rerankTimer));
        diagnostics.put("generateMs", elapsed(generationTimer));
        diagnostics.put("indexAlias", version.getIndexAlias());
        diagnostics.put("appliedFilters", denseFilters);
        return diagnostics;
    }

    private long elapsed(StopWatch watch) {
        return watch.isRunning() ? 0L : watch.getTotalTimeMillis();
    }

    private void stopIfRunning(StopWatch watch) {
        if (watch.isRunning()) {
            watch.stop();
        }
    }

    private DocumentRecord resolveDocument(QueryRequest request) {
        if (request.getDocumentId() != null) {
            DocumentRecord document = documentRepository.findById(request.getDocumentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + request.getDocumentId()));
            validateDocumentReady(document);
            return document;
        }
        if (request.getTenantId() != null && !request.getTenantId().isBlank()) {
            DocumentRecord document = documentRepository.findFirstByTenantIdAndStatusOrderByUploadedAtDesc(
                            request.getTenantId(),
                            com.rupesh.rag.ingestion.model.DocumentLifecycleStatus.READY)
                    .orElseThrow(() -> new ResourceNotFoundException("No documents indexed for tenant " + request.getTenantId()));
            validateDocumentReady(document);
            return document;
        }
        DocumentRecord document = documentRepository.findFirstByStatusOrderByUploadedAtDesc(
                        com.rupesh.rag.ingestion.model.DocumentLifecycleStatus.READY)
                .orElseThrow(() -> new ResourceNotFoundException("No documents indexed"));
        validateDocumentReady(document);
        return document;
    }

    private DocumentVersionRecord resolveVersion(DocumentRecord document, UUID requestedVersionId) {
        UUID versionId = requestedVersionId != null ? requestedVersionId : document.getActiveVersionId();
        DocumentVersionRecord version = versionRepository.findById(versionId)
                .orElseThrow(() -> new ResourceNotFoundException("Document version missing for " + versionId));
        if (!version.getDocumentId().equals(document.getId())) {
            throw new IllegalArgumentException("Requested version does not belong to document " + document.getId());
        }
        if (version.getStatus() != com.rupesh.rag.ingestion.model.DocumentVersionStatus.READY) {
            throw new IllegalStateException("Document version is not ready for query: " + version.getId() + " status=" + version.getStatus());
        }
        return version;
    }

    private void validateDocumentReady(DocumentRecord document) {
        if (document.getStatus() != com.rupesh.rag.ingestion.model.DocumentLifecycleStatus.READY) {
            throw new IllegalStateException("Document is not ready for query: " + document.getId() + " status=" + document.getStatus());
        }
        if (document.getActiveVersionId() == null) {
            throw new IllegalStateException("Document has no active version available for query: " + document.getId());
        }
    }

    private Map<String, Object> denseFilters(String tenantId, DocumentVersionRecord version, List<String> aclTags) {
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("tenantId", tenantId);
        filters.put("documentVersionId", version.getId().toString());
        filters.put("aclTags", aclTags);
        return filters;
    }

    private List<String> aclTags(String tenantId, List<String> requestAccessTags) {
        if (requestAccessTags == null || requestAccessTags.isEmpty()) {
            return List.of();
        }
        return requestAccessTags.stream()
                .filter(tag -> tag != null && !tag.isBlank())
                .map(String::trim)
                .filter(tag -> !tag.equals(tenantId))
                .distinct()
                .toList();
    }

    private List<RetrievedChunk> merge(List<RetrievedChunk> dense, List<RetrievedChunk> lexical, int limit) {
        Map<UUID, Double> scores = new LinkedHashMap<>();
        accumulate(scores, dense);
        accumulate(scores, lexical);

        Map<UUID, RetrievedChunk> byId = new LinkedHashMap<>();
        dense.forEach(chunk -> byId.putIfAbsent(chunk.getChunkId(), chunk));
        lexical.forEach(chunk -> byId.putIfAbsent(chunk.getChunkId(), chunk));

        return scores.entrySet().stream()
                .sorted((left, right) -> Double.compare(right.getValue(), left.getValue()))
                .limit(limit)
                .map(entry -> {
                    RetrievedChunk chunk = byId.get(entry.getKey());
                    chunk.setRerankScore(entry.getValue());
                    return chunk;
                })
                .toList();
    }

    private void accumulate(Map<UUID, Double> scores, List<RetrievedChunk> ranked) {
        for (int index = 0; index < ranked.size(); index++) {
            scores.merge(ranked.get(index).getChunkId(), 1.0 / (60 + index + 1), Double::sum);
        }
    }

    private List<RetrievedChunk> neighborExpand(UUID documentVersionId, List<RetrievedChunk> seeds) {
        if (!properties.getRetrieval().isEnableNeighborExpansion()) {
            return seeds;
        }
        Map<UUID, RetrievedChunk> expanded = new LinkedHashMap<>();
        seeds.forEach(chunk -> expanded.put(chunk.getChunkId(), chunk));
        for (RetrievedChunk seed : seeds) {
            if (seed.getChunkIndex() == null) {
                continue;
            }
            chunkMetadataRepository.findByDocumentVersionIdAndChunkIndexBetween(documentVersionId, seed.getChunkIndex() - 1, seed.getChunkIndex() + 1)
                    .forEach(meta -> expanded.computeIfAbsent(meta.getChunkId(), id -> RetrievedChunk.builder()
                            .chunkId(meta.getChunkId())
                            .documentId(meta.getDocumentId())
                            .chunkIndex(meta.getChunkIndex())
                            .sectionTitle(meta.getSectionTitle())
                            .subsectionTitle(meta.getSubsectionTitle())
                            .pageNumber(meta.getPageNumber())
                            .fileName(seed.getFileName())
                            .documentTitle(seed.getDocumentTitle())
                            .content(chunkRecordRepository.findById(meta.getChunkId()).map(record -> record.getContent()).orElse(""))
                            .vectorScore(seed.getVectorScore() * 0.95d)
                            .rerankScore(seed.getRerankScore() * 0.95d)
                            .neighborExpanded(true)
                            .build()));
        }
        return new ArrayList<>(new LinkedHashSet<>(expanded.values())).stream()
                .limit(properties.getRetrieval().getFinalTopK())
                .toList();
    }

    private SourceCitation toCitation(RetrievedChunk chunk) {
        return SourceCitation.builder()
                .documentId(chunk.getDocumentId())
                .chunkId(chunk.getChunkId())
                .sectionTitle(chunk.getSectionTitle())
                .subsectionTitle(chunk.getSubsectionTitle())
                .pageNumber(chunk.getPageNumber())
                .fileName(chunk.getFileName())
                .contentPreview(chunk.getContent())
                .build();
    }
}
