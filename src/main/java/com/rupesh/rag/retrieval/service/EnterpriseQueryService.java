package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.common.exception.ResourceNotFoundException;
import com.rupesh.rag.api.query.dto.QueryRequest;
import com.rupesh.rag.api.query.dto.QueryResponse;
import com.rupesh.rag.conversation.model.ChatMessage;
import com.rupesh.rag.conversation.service.ConversationLedgerService;
import com.rupesh.rag.generation.spi.AnswerGenerator;
import com.rupesh.rag.indexing.repository.ChunkRecordRepository;
import com.rupesh.rag.indexing.repository.ChunkMetadataRecordRepository;
import com.rupesh.rag.indexing.entity.ChunkMetadataRecord;
import com.rupesh.rag.indexing.entity.ChunkRecord;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.util.StopWatch;

@Service
@RequiredArgsConstructor
public class EnterpriseQueryService {

    private static final Pattern CITATION_MARKER = Pattern.compile("\\[S(\\d+)]");
    private Executor retrievalExecutor = Runnable::run;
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

    @Autowired
    void setRetrievalExecutor(@Qualifier("retrievalExecutor") Executor retrievalExecutor) {
        this.retrievalExecutor = retrievalExecutor;
    }

    public QueryResponse query(QueryRequest request) {
        return executeQuery(request, QueryStreamListener.NO_OP, false);
    }

    public QueryResponse queryStreaming(QueryRequest request, QueryStreamListener listener) {
        return executeQuery(request, listener, true);
    }

    private QueryResponse executeQuery(QueryRequest request, QueryStreamListener listener, boolean streaming) {
        StopWatch queryTimer = new StopWatch();
        queryTimer.start();
        List<DocumentRecord> documents = resolveDocuments(request);
        List<DocumentVersionRecord> versions = resolveVersions(documents, request.getDocumentVersionId());
        DocumentRecord document = documents.getFirst();
        DocumentVersionRecord version = versions.getFirst();
        String tenantId = request.getTenantId() == null || request.getTenantId().isBlank()
                ? document.getTenantId()
                : request.getTenantId();
        if (documents.stream().anyMatch(candidate -> !tenantId.equals(candidate.getTenantId()))) {
            throw new AccessDeniedException("Requested tenant does not own every target document");
        }
        List<String> aclTags = aclTags(tenantId, request.getAccessTags());
        List<ChatMessage> conversationHistory = List.of();
        String rewrittenQuery = null;
        String normalizedQuery = null;
        String retrievalQuery = null;
        Map<String, Object> denseFilters = denseFilters(tenantId, versions, aclTags);
        List<RetrievedChunk> dense = List.of();
        List<RetrievedChunk> lexical = List.of();
        List<RetrievedChunk> merged = List.of();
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

            String effectiveRetrievalQuery = retrievalQuery;
            denseSearchTimer.start();
            lexicalSearchTimer.start();
            CompletableFuture<List<RetrievedChunk>> denseFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return hydrateDenseResults(denseSearch(
                            versions, queryEmbedding, denseTopK, tenantId, aclTags));
                } finally {
                    denseSearchTimer.stop();
                }
            }, retrievalExecutor);
            CompletableFuture<List<RetrievedChunk>> lexicalFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return versions.size() == 1
                            ? lexicalRetriever.search(
                                    tenantId,
                                    version.getId(),
                                    version.getLanguageCode(),
                                    effectiveRetrievalQuery,
                                    lexicalTopK,
                                    aclTags)
                            : lexicalRetriever.searchCorpus(
                                    tenantId,
                                    versions.stream().map(DocumentVersionRecord::getId).toList(),
                                    version.getLanguageCode(),
                                    effectiveRetrievalQuery,
                                    lexicalTopK,
                                    aclTags);
                } finally {
                    lexicalSearchTimer.stop();
                }
            }, retrievalExecutor);
            dense = join(denseFuture);
            lexical = join(lexicalFuture);

            merged = merge(dense, lexical, properties.getRetrieval().getFinalTopK() * 2);
            Reranker reranker = rerankerRegistry.defaultReranker();
            rerankerProvider = reranker.providerId();
            rerankTimer.start();
            List<RetrievedChunk> reranked = reranker.rerank(retrievalQuery, merged, properties.getRetrieval().getFinalTopK());
            rerankTimer.stop();
            List<RetrievedChunk> expandedChunks = neighborExpand(versions, reranked);
            trimmed = contextBudgetService.trimToBudget(expandedChunks);
            finalChunks = trimmed.chunks();

            List<RetrievedChunk> groundedChunks = finalChunks;
            List<SourceCitation> citations = java.util.stream.IntStream.range(0, groundedChunks.size())
                    .mapToObj(index -> toCitation(groundedChunks.get(index), index + 1))
                    .toList();
            listener.onSources(citations);

            String prompt = promptBuilder.build(request.getQuery(), finalChunks, conversationHistory);
            generationTimer.start();
            String answer = streaming
                    ? answerGenerator.generateStreaming(request.getQuery(), prompt, List.of(), listener::onAnswerDelta)
                    : answerGenerator.generate(request.getQuery(), prompt, List.of());
            generationTimer.stop();
            validateGroundedAnswer(answer, finalChunks.size());
            UUID conversationId = conversationLedgerService.append(request.getConversationId(), tenantId, request.getQuery(), answer);
            Map<String, Object> diagnostics = diagnostics(
                    dense,
                    lexical,
                    merged,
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
            diagnostics.put("scopeDocumentCount", documents.size());
            diagnostics.put("scopeVersionIds", versions.stream().map(DocumentVersionRecord::getId).toList());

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
                    .activeVersionId(versions.size() == 1 ? version.getId() : null)
                    .activeIndexVersion(versions.stream().map(DocumentVersionRecord::getIndexAlias).distinct().count() == 1
                            ? version.getIndexAlias()
                            : null)
                    .diagnostics(diagnostics)
                    .build();
        } catch (Exception ex) {
            stopIfRunning(queryTimer);
            Map<String, Object> failureDiagnostics = diagnostics(
                    dense,
                    lexical,
                    merged,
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
            List<RetrievedChunk> merged,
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
        diagnostics.put("denseCandidateChunkIds", chunkIds(dense));
        diagnostics.put("lexicalCandidateChunkIds", chunkIds(lexical));
        diagnostics.put("hybridCandidateChunkIds", chunkIds(merged));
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

    private List<UUID> chunkIds(List<RetrievedChunk> chunks) {
        return chunks.stream().map(RetrievedChunk::getChunkId).filter(java.util.Objects::nonNull).toList();
    }

    private long elapsed(StopWatch watch) {
        return watch.isRunning() ? 0L : watch.getTotalTimeMillis();
    }

    private static <T> T join(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw ex;
        }
    }

    private void stopIfRunning(StopWatch watch) {
        if (watch.isRunning()) {
            watch.stop();
        }
    }

    private List<DocumentRecord> resolveDocuments(QueryRequest request) {
        if (request.getDocumentId() != null) {
            DocumentRecord document = documentRepository.findById(request.getDocumentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + request.getDocumentId()));
            validateDocumentReady(document);
            return List.of(document);
        }
        if (request.getDocumentIds() != null && !request.getDocumentIds().isEmpty()) {
            List<UUID> requestedIds = request.getDocumentIds().stream().distinct().toList();
            List<DocumentRecord> documents = documentRepository.findAllById(requestedIds);
            if (documents.size() != requestedIds.size()) {
                throw new ResourceNotFoundException("One or more requested documents were not found");
            }
            documents.forEach(this::validateDocumentReady);
            return documents;
        }
        if (request.getTenantId() != null && !request.getTenantId().isBlank()) {
            List<DocumentRecord> documents = documentRepository.findByTenantIdAndStatusOrderByUploadedAtDesc(
                            request.getTenantId(),
                            com.rupesh.rag.ingestion.model.DocumentLifecycleStatus.READY);
            if (documents.isEmpty()) {
                throw new ResourceNotFoundException("No documents indexed for tenant " + request.getTenantId());
            }
            documents.forEach(this::validateDocumentReady);
            return documents;
        }
        DocumentRecord document = documentRepository.findFirstByStatusOrderByUploadedAtDesc(
                        com.rupesh.rag.ingestion.model.DocumentLifecycleStatus.READY)
                .orElseThrow(() -> new ResourceNotFoundException("No documents indexed"));
        validateDocumentReady(document);
        return List.of(document);
    }

    private List<DocumentVersionRecord> resolveVersions(List<DocumentRecord> documents, UUID requestedVersionId) {
        if (requestedVersionId != null && documents.size() != 1) {
            throw new IllegalArgumentException("documentVersionId can only be used with one document");
        }
        List<UUID> versionIds = documents.stream()
                .map(document -> requestedVersionId != null ? requestedVersionId : document.getActiveVersionId())
                .toList();
        Map<UUID, DocumentVersionRecord> versionsById = new LinkedHashMap<>();
        if (versionIds.size() == 1) {
            versionRepository.findById(versionIds.getFirst())
                    .ifPresent(candidate -> versionsById.put(candidate.getId(), candidate));
        } else {
            versionRepository.findAllById(versionIds)
                    .forEach(candidate -> versionsById.put(candidate.getId(), candidate));
        }
        List<DocumentVersionRecord> versions = new ArrayList<>(versionIds.size());
        for (int index = 0; index < documents.size(); index++) {
            DocumentRecord document = documents.get(index);
            UUID versionId = versionIds.get(index);
            DocumentVersionRecord version = versionsById.get(versionId);
            if (version == null) {
                throw new ResourceNotFoundException("Document version missing for " + versionId);
            }
            if (!version.getDocumentId().equals(document.getId())) {
                throw new IllegalArgumentException("Requested version does not belong to document " + document.getId());
            }
            if (version.getStatus() != com.rupesh.rag.ingestion.model.DocumentVersionStatus.READY) {
                throw new IllegalStateException(
                        "Document version is not ready for query: " + version.getId() + " status=" + version.getStatus());
            }
            versions.add(version);
        }
        return versions;
    }

    private void validateDocumentReady(DocumentRecord document) {
        if (document.getStatus() != com.rupesh.rag.ingestion.model.DocumentLifecycleStatus.READY) {
            throw new IllegalStateException("Document is not ready for query: " + document.getId() + " status=" + document.getStatus());
        }
        if (document.getActiveVersionId() == null) {
            throw new IllegalStateException("Document has no active version available for query: " + document.getId());
        }
    }

    private Map<String, Object> denseFilters(
            String tenantId,
            List<DocumentVersionRecord> versions,
            List<String> aclTags) {
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("tenantId", tenantId);
        List<String> versionIds = versions.stream().map(version -> version.getId().toString()).toList();
        filters.put("documentVersionId", versionIds.size() == 1 ? versionIds.getFirst() : versionIds);
        filters.put("embeddingModel", embeddingProviderRegistry.defaultProvider().modelId());
        filters.put("aclTags", aclTags);
        return filters;
    }

    private List<RetrievedChunk> denseSearch(
            List<DocumentVersionRecord> versions,
            List<Float> queryEmbedding,
            int limit,
            String tenantId,
            List<String> aclTags) {
        Map<String, List<DocumentVersionRecord>> byCollection = versions.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        DocumentVersionRecord::getIndexAlias,
                        LinkedHashMap::new,
                        java.util.stream.Collectors.toList()));
        return byCollection.entrySet().stream()
                .flatMap(entry -> vectorIndex.search(
                                entry.getKey(),
                                queryEmbedding,
                                limit,
                                denseFilters(tenantId, entry.getValue(), aclTags))
                        .stream())
                .sorted((left, right) -> Double.compare(right.getVectorScore(), left.getVectorScore()))
                .limit(limit)
                .toList();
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

    private List<RetrievedChunk> neighborExpand(
            List<DocumentVersionRecord> scopeVersions,
            List<RetrievedChunk> seeds) {
        if (!properties.getRetrieval().isEnableNeighborExpansion()) {
            return seeds;
        }
        Map<UUID, RetrievedChunk> expanded = new LinkedHashMap<>();
        seeds.forEach(chunk -> expanded.put(chunk.getChunkId(), chunk));
        UUID singleVersionId = scopeVersions.size() == 1 ? scopeVersions.getFirst().getId() : null;
        Map<String, RetrievedChunk> desiredNeighbors = new LinkedHashMap<>();
        List<UUID> versionIds = new ArrayList<>();
        List<Integer> chunkIndexes = new ArrayList<>();
        for (RetrievedChunk seed : seeds) {
            UUID versionId = seed.getDocumentVersionId() == null ? singleVersionId : seed.getDocumentVersionId();
            if (seed.getChunkIndex() == null || versionId == null) {
                continue;
            }
            versionIds.add(versionId);
            for (int index = Math.max(0, seed.getChunkIndex() - 1); index <= seed.getChunkIndex() + 1; index++) {
                chunkIndexes.add(index);
                desiredNeighbors.put(versionId + ":" + index, seed);
            }
        }
        if (desiredNeighbors.isEmpty()) {
            return seeds;
        }
        List<ChunkMetadataRecord> neighborMetadata = chunkMetadataRepository.findNeighbors(
                versionIds.stream().distinct().toList(),
                chunkIndexes.stream().distinct().toList());
        Map<UUID, ChunkRecord> neighborContent = new LinkedHashMap<>();
        chunkRecordRepository.findAllById(neighborMetadata.stream().map(ChunkMetadataRecord::getChunkId).toList())
                .forEach(record -> neighborContent.put(record.getChunkId(), record));
        for (ChunkMetadataRecord metadata : neighborMetadata) {
            RetrievedChunk seed = desiredNeighbors.get(metadata.getDocumentVersionId() + ":" + metadata.getChunkIndex());
            ChunkRecord content = neighborContent.get(metadata.getChunkId());
            if (seed == null || content == null) {
                continue;
            }
            expanded.computeIfAbsent(metadata.getChunkId(), id -> RetrievedChunk.builder()
                    .chunkId(metadata.getChunkId())
                    .documentId(metadata.getDocumentId())
                    .documentVersionId(metadata.getDocumentVersionId())
                    .chunkIndex(metadata.getChunkIndex())
                    .sectionTitle(metadata.getSectionTitle())
                    .subsectionTitle(metadata.getSubsectionTitle())
                    .pageNumber(metadata.getPageNumber())
                    .fileName(seed.getFileName())
                    .documentTitle(seed.getDocumentTitle())
                    .content(content.getContent())
                    .vectorScore(seed.getVectorScore() * 0.95d)
                    .rerankScore(seed.getRerankScore() * 0.95d)
                    .neighborExpanded(true)
                    .build());
        }
        return new ArrayList<>(new LinkedHashSet<>(expanded.values())).stream()
                .limit(properties.getRetrieval().getFinalTopK())
                .toList();
    }

    private List<RetrievedChunk> hydrateDenseResults(List<RetrievedChunk> ranked) {
        List<UUID> missingContentIds = ranked.stream()
                .filter(chunk -> chunk.getContent() == null)
                .map(RetrievedChunk::getChunkId)
                .distinct()
                .toList();
        if (missingContentIds.isEmpty()) {
            return ranked;
        }

        Map<UUID, ChunkRecord> contentById = new LinkedHashMap<>();
        chunkRecordRepository.findAllById(missingContentIds)
                .forEach(record -> contentById.put(record.getChunkId(), record));
        Map<UUID, ChunkMetadataRecord> metadataByChunkId = new LinkedHashMap<>();
        chunkMetadataRepository.findByChunkIdIn(missingContentIds)
                .forEach(record -> metadataByChunkId.put(record.getChunkId(), record));

        List<UUID> documentIds = metadataByChunkId.values().stream()
                .map(ChunkMetadataRecord::getDocumentId)
                .distinct()
                .toList();
        Map<UUID, DocumentRecord> documentsById = new LinkedHashMap<>();
        documentRepository.findAllById(documentIds)
                .forEach(record -> documentsById.put(record.getId(), record));

        List<RetrievedChunk> hydrated = new ArrayList<>(ranked.size());
        for (RetrievedChunk result : ranked) {
            if (result.getContent() != null) {
                hydrated.add(result);
                continue;
            }
            ChunkRecord content = contentById.get(result.getChunkId());
            ChunkMetadataRecord metadata = metadataByChunkId.get(result.getChunkId());
            if (content == null || metadata == null) {
                continue;
            }
            DocumentRecord document = documentsById.get(metadata.getDocumentId());
            hydrated.add(RetrievedChunk.builder()
                    .chunkId(result.getChunkId())
                    .documentId(metadata.getDocumentId())
                    .documentVersionId(metadata.getDocumentVersionId())
                    .chunkIndex(metadata.getChunkIndex())
                    .sectionTitle(metadata.getSectionTitle())
                    .subsectionTitle(metadata.getSubsectionTitle())
                    .pageNumber(metadata.getPageNumber())
                    .fileName(document == null ? null : document.getFileName())
                    .documentTitle(document == null ? null : document.getFileName())
                    .content(content.getContent())
                    .vectorScore(result.getVectorScore())
                    .rerankScore(result.getRerankScore())
                    .neighborExpanded(false)
                    .build());
        }
        return hydrated;
    }

    private void validateGroundedAnswer(String answer, int sourceCount) {
        if (!properties.getFeatures().isEnforceGroundedCitations()) {
            return;
        }
        if (answer == null || answer.isBlank()) {
            throw new IllegalStateException("Answer provider returned an empty answer");
        }
        if (answer.toLowerCase(java.util.Locale.ROOT).contains("i do not know based on the provided documents")) {
            return;
        }
        Matcher matcher = CITATION_MARKER.matcher(answer);
        boolean found = false;
        while (matcher.find()) {
            found = true;
            int source = Integer.parseInt(matcher.group(1));
            if (source < 1 || source > sourceCount) {
                throw new IllegalStateException("Answer referenced an unknown citation marker [S" + source + "]");
            }
        }
        if (!found) {
            throw new IllegalStateException("Grounded answer must include at least one citation marker");
        }
    }

    private SourceCitation toCitation(RetrievedChunk chunk, int citationNumber) {
        return SourceCitation.builder()
                .citationId("S" + citationNumber)
                .documentId(chunk.getDocumentId())
                .chunkId(chunk.getChunkId())
                .sectionTitle(chunk.getSectionTitle())
                .subsectionTitle(chunk.getSubsectionTitle())
                .pageNumber(chunk.getPageNumber())
                .fileName(chunk.getFileName())
                .contentPreview(preview(chunk.getContent(), 500))
                .build();
    }

    private static String preview(String content, int maxLength) {
        if (content == null || content.length() <= maxLength) {
            return content;
        }
        return content.substring(0, maxLength);
    }
}
