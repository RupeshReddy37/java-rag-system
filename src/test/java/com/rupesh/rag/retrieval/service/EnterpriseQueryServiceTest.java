package com.rupesh.rag.retrieval.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rupesh.rag.api.query.dto.QueryRequest;
import com.rupesh.rag.api.query.dto.QueryResponse;
import com.rupesh.rag.conversation.model.ChatMessage;
import com.rupesh.rag.conversation.service.ConversationLedgerService;
import com.rupesh.rag.generation.spi.AnswerGenerator;
import com.rupesh.rag.indexing.repository.ChunkMetadataRecordRepository;
import com.rupesh.rag.indexing.repository.ChunkRecordRepository;
import com.rupesh.rag.indexing.service.EmbeddingProviderRegistry;
import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.service.PlatformMetricsRecorder;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import com.rupesh.rag.retrieval.spi.LexicalRetriever;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class EnterpriseQueryServiceTest {

    @Test
    void queryUsesTenantAndAccessTagsInDenseAndLexicalFilters() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryPreprocessor queryPreprocessor = new EnterpriseQueryPreprocessor();
        EnterpriseQueryExpansionService queryExpansionService = new EnterpriseQueryExpansionService(properties);
        EnterpriseConversationQueryRewriter conversationQueryRewriter = new EnterpriseConversationQueryRewriter();
        EnterpriseContextBudgetService contextBudgetService = new EnterpriseContextBudgetService(properties);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\",\"finance\"]")
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.READY)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .createdAt(OffsetDateTime.now())
                .build();

        EmbeddingProvider embeddingProvider = new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "test";
            }

            @Override
            public String modelId() {
                return "test-model";
            }

            @Override
            public List<Float> embed(String text) {
                return List.of(0.1f, 0.2f);
            }

            @Override
            public List<List<Float>> embedBatch(List<String> texts) {
                return texts.stream().map(text -> List.of(0.1f, 0.2f)).toList();
            }
        };

        HeuristicReranker reranker = new HeuristicReranker(properties);
        RetrievedChunk chunk = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(documentId)
                .chunkIndex(0)
                .sectionTitle("Overview")
                .fileName("doc.txt")
                .documentTitle("doc.txt")
                .content("Finance overview")
                .vectorScore(0.9d)
                .rerankScore(0.9d)
                .neighborExpanded(false)
                .build();

        when(documentRepository.findById(documentId)).thenReturn(java.util.Optional.of(document));
        when(versionRepository.findById(versionId)).thenReturn(java.util.Optional.of(version));
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(vectorIndex.search(anyString(), anyList(), anyInt(), anyMap())).thenReturn(List.of(chunk));
        when(lexicalRetriever.search(anyString(), any(UUID.class), anyString(), anyString(), anyInt(), anyList())).thenReturn(List.of(chunk));
        when(rerankerRegistry.defaultReranker()).thenReturn(reranker);
        when(promptBuilder.build(anyString(), anyList())).thenReturn("prompt");
        when(answerGenerator.generate(anyString(), anyString(), anyList())).thenReturn("answer");
        when(conversationLedgerService.read(any(), anyString())).thenReturn(List.of());
        when(conversationLedgerService.append(any(), anyString(), anyString(), anyString())).thenReturn(UUID.randomUUID());
        when(chunkMetadataRepository.findByDocumentVersionIdAndChunkIndexBetween(any(UUID.class), anyInt(), anyInt())).thenReturn(List.of());

        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                queryPreprocessor,
                queryExpansionService,
                conversationQueryRewriter,
                contextBudgetService,
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        QueryRequest request = new QueryRequest();
        request.setQuery("finance");
        request.setDocumentId(documentId);
        request.setTenantId("tenant-a");
        request.setAccessTags(List.of("finance"));

        QueryResponse response = service.query(request);

        ArgumentCaptor<Map<String, Object>> denseFilterCaptor = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<EnterpriseRetrievalLogService.QueryLogCommand> logCaptor =
                ArgumentCaptor.forClass(EnterpriseRetrievalLogService.QueryLogCommand.class);
        org.mockito.Mockito.verify(vectorIndex).search(anyString(), anyList(), anyInt(), denseFilterCaptor.capture());
        org.mockito.Mockito.verify(retrievalLogService).log(logCaptor.capture());
        org.mockito.Mockito.verify(lexicalRetriever).search(
                "tenant-a",
                versionId,
                version.getLanguageCode(),
                "finance",
                properties.getRetrieval().getLexicalTopK(),
                List.of("finance"));

        assertThat(denseFilterCaptor.getValue())
                .containsEntry("tenantId", "tenant-a")
                .containsEntry("documentVersionId", versionId.toString())
                .containsEntry("aclTags", List.of("finance"));
        assertThat(logCaptor.getValue().tenantId()).isEqualTo("tenant-a");
        assertThat(logCaptor.getValue().documentId()).isEqualTo(documentId);
        assertThat(logCaptor.getValue().documentVersionId()).isEqualTo(versionId);
        assertThat(logCaptor.getValue().rawQuery()).isEqualTo("finance");
        assertThat(logCaptor.getValue().expandedQuery()).isEqualTo("finance");
        assertThat(logCaptor.getValue().success()).isTrue();
        assertThat(logCaptor.getValue().accessTags()).containsExactly("finance");
        assertThat(response.getActiveIndexVersion()).isEqualTo("rag_chunks_doc_v1");
        assertThat(response.getDiagnostics())
                .containsEntry("normalizedQuery", "finance")
                .containsEntry("expandedQuery", "finance")
                .containsEntry("rewrittenQuery", "finance")
                .containsEntry("conversationHistorySize", 0)
                .containsEntry("contextTokenCount", 4);
    }

    @Test
    void queryExpandsSynonymsAndTrimsContextToBudget() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getRetrieval().setMaxContextTokens(3);
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryPreprocessor queryPreprocessor = new EnterpriseQueryPreprocessor();
        EnterpriseQueryExpansionService queryExpansionService = new EnterpriseQueryExpansionService(properties);
        EnterpriseConversationQueryRewriter conversationQueryRewriter = new EnterpriseConversationQueryRewriter();
        EnterpriseContextBudgetService contextBudgetService = new EnterpriseContextBudgetService(properties);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.READY)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .languageCode("en")
                .createdAt(OffsetDateTime.now())
                .build();

        EmbeddingProvider embeddingProvider = new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "test";
            }

            @Override
            public String modelId() {
                return "test-model";
            }

            @Override
            public List<Float> embed(String text) {
                return List.of(0.1f, 0.2f);
            }

            @Override
            public List<List<Float>> embedBatch(List<String> texts) {
                return texts.stream().map(text -> List.of(0.1f, 0.2f)).toList();
            }
        };

        HeuristicReranker reranker = new HeuristicReranker(properties);
        RetrievedChunk chunk = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(documentId)
                .chunkIndex(0)
                .sectionTitle("Overview")
                .fileName("doc.txt")
                .documentTitle("doc.txt")
                .content("JWT security design guidance")
                .vectorScore(0.9d)
                .rerankScore(0.9d)
                .neighborExpanded(false)
                .build();

        when(documentRepository.findById(documentId)).thenReturn(java.util.Optional.of(document));
        when(versionRepository.findById(versionId)).thenReturn(java.util.Optional.of(version));
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(vectorIndex.search(anyString(), anyList(), anyInt(), anyMap())).thenReturn(List.of(chunk));
        when(lexicalRetriever.search(anyString(), any(UUID.class), anyString(), anyString(), anyInt(), anyList())).thenReturn(List.of(chunk));
        when(rerankerRegistry.defaultReranker()).thenReturn(reranker);
        when(promptBuilder.build(anyString(), anyList())).thenReturn("prompt");
        when(answerGenerator.generate(anyString(), anyString(), anyList())).thenReturn("answer");
        when(conversationLedgerService.read(any(), anyString())).thenReturn(List.of());
        when(conversationLedgerService.append(any(), anyString(), anyString(), anyString())).thenReturn(UUID.randomUUID());
        when(chunkMetadataRepository.findByDocumentVersionIdAndChunkIndexBetween(any(UUID.class), anyInt(), anyInt())).thenReturn(List.of());

        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                queryPreprocessor,
                queryExpansionService,
                conversationQueryRewriter,
                contextBudgetService,
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        QueryRequest request = new QueryRequest();
        request.setQuery(" JWT ");
        request.setDocumentId(documentId);
        request.setTenantId("tenant-a");

        QueryResponse response = service.query(request);

        org.mockito.Mockito.verify(vectorIndex).search(anyString(), anyList(), anyInt(), anyMap());
        org.mockito.Mockito.verify(lexicalRetriever).search(
                "tenant-a",
                versionId,
                "en",
                "jwt json web token",
                properties.getRetrieval().getLexicalTopK(),
                List.of());
        assertThat(response.getDiagnostics())
                .containsEntry("rewrittenQuery", " JWT ")
                .containsEntry("normalizedQuery", "jwt")
                .containsEntry("expandedQuery", "jwt json web token");
        assertThat(((List<?>) response.getCitations())).hasSize(1);
        assertThat(response.getCitations().getFirst().getContentPreview()).endsWith("...");
        assertThat((Integer) response.getDiagnostics().get("contextTokenCount")).isLessThanOrEqualTo(3);
    }

    @Test
    void queryUsesPersistedConversationHistoryForFollowUpRewriting() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryPreprocessor queryPreprocessor = new EnterpriseQueryPreprocessor();
        EnterpriseQueryExpansionService queryExpansionService = new EnterpriseQueryExpansionService(properties);
        EnterpriseConversationQueryRewriter conversationQueryRewriter = new EnterpriseConversationQueryRewriter();
        EnterpriseContextBudgetService contextBudgetService = new EnterpriseContextBudgetService(properties);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.READY)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .languageCode("en")
                .createdAt(OffsetDateTime.now())
                .build();

        EmbeddingProvider embeddingProvider = new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "test";
            }

            @Override
            public String modelId() {
                return "test-model";
            }

            @Override
            public List<Float> embed(String text) {
                return List.of(0.1f, 0.2f);
            }

            @Override
            public List<List<Float>> embedBatch(List<String> texts) {
                return texts.stream().map(text -> List.of(0.1f, 0.2f)).toList();
            }
        };

        HeuristicReranker reranker = new HeuristicReranker(properties);
        RetrievedChunk chunk = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(documentId)
                .chunkIndex(0)
                .sectionTitle("Overview")
                .fileName("doc.txt")
                .documentTitle("doc.txt")
                .content("Finance retention details")
                .vectorScore(0.9d)
                .rerankScore(0.9d)
                .neighborExpanded(false)
                .build();

        when(documentRepository.findById(documentId)).thenReturn(java.util.Optional.of(document));
        when(versionRepository.findById(versionId)).thenReturn(java.util.Optional.of(version));
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(vectorIndex.search(anyString(), anyList(), anyInt(), anyMap())).thenReturn(List.of(chunk));
        when(lexicalRetriever.search(anyString(), any(UUID.class), anyString(), anyString(), anyInt(), anyList())).thenReturn(List.of(chunk));
        when(rerankerRegistry.defaultReranker()).thenReturn(reranker);
        when(promptBuilder.build(anyString(), anyList(), anyList())).thenReturn("prompt");
        when(answerGenerator.generate(anyString(), anyString(), anyList())).thenReturn("answer");
        when(conversationLedgerService.read(conversationId, "tenant-a")).thenReturn(List.of(
                ChatMessage.builder().role(ChatMessage.Role.USER).content("finance retention policy").build(),
                ChatMessage.builder().role(ChatMessage.Role.ASSISTANT).content("answer").build()));
        when(conversationLedgerService.append(any(), anyString(), anyString(), anyString())).thenReturn(conversationId);
        when(chunkMetadataRepository.findByDocumentVersionIdAndChunkIndexBetween(any(UUID.class), anyInt(), anyInt())).thenReturn(List.of());

        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                queryPreprocessor,
                queryExpansionService,
                conversationQueryRewriter,
                contextBudgetService,
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        QueryRequest request = new QueryRequest();
        request.setQuery("what about jwt?");
        request.setDocumentId(documentId);
        request.setTenantId("tenant-a");
        request.setConversationId(conversationId);

        QueryResponse response = service.query(request);

        org.mockito.Mockito.verify(lexicalRetriever).search(
                "tenant-a",
                versionId,
                "en",
                "finance retention policy what about jwt? json web token",
                properties.getRetrieval().getLexicalTopK(),
                List.of());
        org.mockito.Mockito.verify(promptBuilder).build(anyString(), anyList(), org.mockito.ArgumentMatchers.argThat(history -> history.size() == 2));
        assertThat(response.getDiagnostics())
                .containsEntry("conversationHistorySize", 2)
                .containsEntry("rewrittenQuery", "finance retention policy what about jwt?")
                .containsEntry("normalizedQuery", "finance retention policy what about jwt?")
                .containsEntry("expandedQuery", "finance retention policy what about jwt? json web token");
    }

    @Test
    void queryLogsFailureWhenGenerationFailsAfterRetrievalCompletes() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryPreprocessor queryPreprocessor = new EnterpriseQueryPreprocessor();
        EnterpriseQueryExpansionService queryExpansionService = new EnterpriseQueryExpansionService(properties);
        EnterpriseConversationQueryRewriter conversationQueryRewriter = new EnterpriseConversationQueryRewriter();
        EnterpriseContextBudgetService contextBudgetService = new EnterpriseContextBudgetService(properties);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.READY)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .languageCode("en")
                .createdAt(OffsetDateTime.now())
                .build();
        EmbeddingProvider embeddingProvider = new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "test";
            }

            @Override
            public String modelId() {
                return "test-model";
            }

            @Override
            public List<Float> embed(String text) {
                return List.of(0.1f, 0.2f);
            }

            @Override
            public List<List<Float>> embedBatch(List<String> texts) {
                return texts.stream().map(text -> List.of(0.1f, 0.2f)).toList();
            }
        };
        HeuristicReranker reranker = new HeuristicReranker(properties);
        RetrievedChunk chunk = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(documentId)
                .chunkIndex(0)
                .sectionTitle("Overview")
                .fileName("doc.txt")
                .documentTitle("doc.txt")
                .content("Finance overview")
                .vectorScore(0.9d)
                .rerankScore(0.9d)
                .neighborExpanded(false)
                .build();

        when(documentRepository.findById(documentId)).thenReturn(java.util.Optional.of(document));
        when(versionRepository.findById(versionId)).thenReturn(java.util.Optional.of(version));
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(vectorIndex.search(anyString(), anyList(), anyInt(), anyMap())).thenReturn(List.of(chunk));
        when(lexicalRetriever.search(anyString(), any(UUID.class), anyString(), anyString(), anyInt(), anyList())).thenReturn(List.of(chunk));
        when(rerankerRegistry.defaultReranker()).thenReturn(reranker);
        when(promptBuilder.build(anyString(), anyList(), anyList())).thenReturn("prompt");
        when(answerGenerator.generate(anyString(), anyString(), anyList())).thenThrow(new IllegalStateException("llm down"));
        when(conversationLedgerService.read(any(), anyString())).thenReturn(List.of());
        when(chunkMetadataRepository.findByDocumentVersionIdAndChunkIndexBetween(any(UUID.class), anyInt(), anyInt())).thenReturn(List.of());

        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                queryPreprocessor,
                queryExpansionService,
                conversationQueryRewriter,
                contextBudgetService,
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        QueryRequest request = new QueryRequest();
        request.setQuery("finance");
        request.setDocumentId(documentId);
        request.setTenantId("tenant-a");

        assertThatThrownBy(() -> service.query(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("llm down");

        ArgumentCaptor<EnterpriseRetrievalLogService.QueryLogCommand> logCaptor =
                ArgumentCaptor.forClass(EnterpriseRetrievalLogService.QueryLogCommand.class);
        org.mockito.Mockito.verify(retrievalLogService).log(logCaptor.capture());
        org.mockito.Mockito.verify(auditEventService).record(
                org.mockito.ArgumentMatchers.eq("QUERY_FAILED"),
                org.mockito.ArgumentMatchers.eq("tenant-a"),
                org.mockito.ArgumentMatchers.eq(documentId),
                org.mockito.ArgumentMatchers.eq(versionId),
                any());
        org.mockito.Mockito.verify(metricsRecorder).recordQuery(
                org.mockito.ArgumentMatchers.eq("heuristic"),
                org.mockito.ArgumentMatchers.eq("FAILED"),
                any(),
                org.mockito.ArgumentMatchers.eq(1),
                org.mockito.ArgumentMatchers.eq(1),
                org.mockito.ArgumentMatchers.eq(1));

        assertThat(logCaptor.getValue().success()).isFalse();
        assertThat(logCaptor.getValue().failureReason()).contains("llm down");
        assertThat(logCaptor.getValue().documentId()).isEqualTo(documentId);
        assertThat(logCaptor.getValue().diagnostics()).containsEntry("error", "llm down");
    }

    @Test
    void queryRejectsDocumentWhenLifecycleStatusIsNotReady() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                new EnterpriseQueryPreprocessor(),
                new EnterpriseQueryExpansionService(properties),
                new EnterpriseConversationQueryRewriter(),
                new EnterpriseContextBudgetService(properties),
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        UUID documentId = UUID.randomUUID();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.PROCESSING)
                .activeVersion(1)
                .activeVersionId(UUID.randomUUID())
                .uploadedAt(OffsetDateTime.now())
                .build();
        when(documentRepository.findById(documentId)).thenReturn(java.util.Optional.of(document));

        QueryRequest request = new QueryRequest();
        request.setQuery("finance");
        request.setDocumentId(documentId);
        request.setTenantId("tenant-a");

        assertThatThrownBy(() -> service.query(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Document is not ready for query");
    }

    @Test
    void queryRejectsDocumentVersionWhenStatusIsNotReady() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                new EnterpriseQueryPreprocessor(),
                new EnterpriseQueryExpansionService(properties),
                new EnterpriseConversationQueryRewriter(),
                new EnterpriseContextBudgetService(properties),
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.PROCESSING)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .createdAt(OffsetDateTime.now())
                .build();
        when(documentRepository.findById(documentId)).thenReturn(java.util.Optional.of(document));
        when(versionRepository.findById(versionId)).thenReturn(java.util.Optional.of(version));

        QueryRequest request = new QueryRequest();
        request.setQuery("finance");
        request.setDocumentId(documentId);
        request.setTenantId("tenant-a");

        assertThatThrownBy(() -> service.query(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Document version is not ready for query");
    }

    @Test
    void queryWithoutDocumentIdSearchesAllReadyDocumentsForTenant() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryPreprocessor queryPreprocessor = new EnterpriseQueryPreprocessor();
        EnterpriseQueryExpansionService queryExpansionService = new EnterpriseQueryExpansionService(properties);
        EnterpriseConversationQueryRewriter conversationQueryRewriter = new EnterpriseConversationQueryRewriter();
        EnterpriseContextBudgetService contextBudgetService = new EnterpriseContextBudgetService(properties);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID secondDocumentId = UUID.randomUUID();
        UUID secondVersionId = UUID.randomUUID();
        DocumentRecord readyDocument = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentRecord secondReadyDocument = DocumentRecord.builder()
                .id(secondDocumentId)
                .tenantId("tenant-a")
                .fileName("doc-2.txt")
                .sha256Hash("hash-2")
                .storagePath("path-2")
                .fileSize(20L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(secondVersionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.READY)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .languageCode("en")
                .createdAt(OffsetDateTime.now())
                .build();
        DocumentVersionRecord secondVersion = DocumentVersionRecord.builder()
                .id(secondVersionId)
                .documentId(secondDocumentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.READY)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .languageCode("en")
                .createdAt(OffsetDateTime.now())
                .build();
        EmbeddingProvider embeddingProvider = new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "test";
            }

            @Override
            public String modelId() {
                return "test-model";
            }

            @Override
            public List<Float> embed(String text) {
                return List.of(0.1f, 0.2f);
            }

            @Override
            public List<List<Float>> embedBatch(List<String> texts) {
                return texts.stream().map(text -> List.of(0.1f, 0.2f)).toList();
            }
        };
        HeuristicReranker reranker = new HeuristicReranker(properties);
        RetrievedChunk chunk = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(documentId)
                .documentVersionId(versionId)
                .chunkIndex(0)
                .sectionTitle("Overview")
                .fileName("doc.txt")
                .documentTitle("doc.txt")
                .content("Finance overview")
                .vectorScore(0.9d)
                .rerankScore(0.9d)
                .neighborExpanded(false)
                .build();

        when(documentRepository.findByTenantIdAndStatusOrderByUploadedAtDesc("tenant-a", DocumentLifecycleStatus.READY))
                .thenReturn(List.of(readyDocument, secondReadyDocument));
        when(versionRepository.findAllById(anyList())).thenReturn(List.of(version, secondVersion));
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(vectorIndex.search(anyString(), anyList(), anyInt(), anyMap())).thenReturn(List.of(chunk));
        when(lexicalRetriever.searchCorpus(anyString(), anyList(), anyString(), anyString(), anyInt(), anyList()))
                .thenReturn(List.of(chunk));
        when(rerankerRegistry.defaultReranker()).thenReturn(reranker);
        when(promptBuilder.build(anyString(), anyList(), anyList())).thenReturn("prompt");
        when(answerGenerator.generate(anyString(), anyString(), anyList())).thenReturn("answer");
        when(conversationLedgerService.read(any(), anyString())).thenReturn(List.of());
        when(conversationLedgerService.append(any(), anyString(), anyString(), anyString())).thenReturn(UUID.randomUUID());
        when(chunkMetadataRepository.findByDocumentVersionIdAndChunkIndexBetween(any(UUID.class), anyInt(), anyInt())).thenReturn(List.of());

        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                queryPreprocessor,
                queryExpansionService,
                conversationQueryRewriter,
                contextBudgetService,
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        QueryRequest request = new QueryRequest();
        request.setQuery("finance");
        request.setTenantId("tenant-a");

        QueryResponse response = service.query(request);

        assertThat(response.getActiveVersionId()).isNull();
        assertThat(response.getDiagnostics()).containsEntry("scopeDocumentCount", 2);
        org.mockito.Mockito.verify(documentRepository)
                .findByTenantIdAndStatusOrderByUploadedAtDesc("tenant-a", DocumentLifecycleStatus.READY);
        org.mockito.Mockito.verify(versionRepository).findAllById(List.of(versionId, secondVersionId));
        org.mockito.Mockito.verify(lexicalRetriever).searchCorpus(
                eq("tenant-a"),
                eq(List.of(versionId, secondVersionId)),
                anyString(),
                anyString(),
                anyInt(),
                anyList());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> filterCaptor = ArgumentCaptor.forClass((Class) Map.class);
        org.mockito.Mockito.verify(vectorIndex).search(
                eq("rag_chunks_doc_v1"), anyList(), anyInt(), filterCaptor.capture());
        assertThat(filterCaptor.getValue())
                .containsEntry("tenantId", "tenant-a")
                .containsEntry("documentVersionId", List.of(versionId.toString(), secondVersionId.toString()));
    }

    @Test
    void queryWithoutTenantUsesLatestReadyDocumentGlobally() {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        VectorIndex vectorIndex = mock(VectorIndex.class);
        LexicalRetriever lexicalRetriever = mock(LexicalRetriever.class);
        RerankerRegistry rerankerRegistry = mock(RerankerRegistry.class);
        EnterprisePromptBuilder promptBuilder = mock(EnterprisePromptBuilder.class);
        AnswerGenerator answerGenerator = mock(AnswerGenerator.class);
        ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        ChunkRecordRepository chunkRecordRepository = mock(ChunkRecordRepository.class);
        ConversationLedgerService conversationLedgerService = mock(ConversationLedgerService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        AuditEventService auditEventService = mock(AuditEventService.class);
        EnterpriseRetrievalLogService retrievalLogService = mock(EnterpriseRetrievalLogService.class);
        PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        EnterpriseQueryPreprocessor queryPreprocessor = new EnterpriseQueryPreprocessor();
        EnterpriseQueryExpansionService queryExpansionService = new EnterpriseQueryExpansionService(properties);
        EnterpriseConversationQueryRewriter conversationQueryRewriter = new EnterpriseConversationQueryRewriter();
        EnterpriseContextBudgetService contextBudgetService = new EnterpriseContextBudgetService(properties);

        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        DocumentRecord readyDocument = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("doc.txt")
                .sha256Hash("hash")
                .storagePath("path")
                .fileSize(10L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.READY)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed")
                .indexAlias("rag_chunks_doc_v1")
                .languageCode("en")
                .createdAt(OffsetDateTime.now())
                .build();
        EmbeddingProvider embeddingProvider = new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "test";
            }

            @Override
            public String modelId() {
                return "test-model";
            }

            @Override
            public List<Float> embed(String text) {
                return List.of(0.1f, 0.2f);
            }

            @Override
            public List<List<Float>> embedBatch(List<String> texts) {
                return texts.stream().map(text -> List.of(0.1f, 0.2f)).toList();
            }
        };
        HeuristicReranker reranker = new HeuristicReranker(properties);
        RetrievedChunk chunk = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(documentId)
                .chunkIndex(0)
                .sectionTitle("Overview")
                .fileName("doc.txt")
                .documentTitle("doc.txt")
                .content("Finance overview")
                .vectorScore(0.9d)
                .rerankScore(0.9d)
                .neighborExpanded(false)
                .build();

        when(documentRepository.findFirstByStatusOrderByUploadedAtDesc(DocumentLifecycleStatus.READY))
                .thenReturn(java.util.Optional.of(readyDocument));
        when(versionRepository.findById(versionId)).thenReturn(java.util.Optional.of(version));
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(vectorIndex.search(anyString(), anyList(), anyInt(), anyMap())).thenReturn(List.of(chunk));
        when(lexicalRetriever.search(anyString(), any(UUID.class), anyString(), anyString(), anyInt(), anyList())).thenReturn(List.of(chunk));
        when(rerankerRegistry.defaultReranker()).thenReturn(reranker);
        when(promptBuilder.build(anyString(), anyList(), anyList())).thenReturn("prompt");
        when(answerGenerator.generate(anyString(), anyString(), anyList())).thenReturn("answer");
        when(conversationLedgerService.read(any(), anyString())).thenReturn(List.of());
        when(conversationLedgerService.append(any(), anyString(), anyString(), anyString())).thenReturn(UUID.randomUUID());
        when(chunkMetadataRepository.findByDocumentVersionIdAndChunkIndexBetween(any(UUID.class), anyInt(), anyInt())).thenReturn(List.of());

        EnterpriseQueryService service = new EnterpriseQueryService(
                documentRepository,
                versionRepository,
                embeddingProviderRegistry,
                vectorIndex,
                lexicalRetriever,
                rerankerRegistry,
                queryPreprocessor,
                queryExpansionService,
                conversationQueryRewriter,
                contextBudgetService,
                promptBuilder,
                answerGenerator,
                chunkMetadataRepository,
                chunkRecordRepository,
                conversationLedgerService,
                properties,
                retrievalLogService,
                auditEventService,
                metricsRecorder);

        QueryRequest request = new QueryRequest();
        request.setQuery("finance");

        QueryResponse response = service.query(request);

        assertThat(response.getActiveVersionId()).isEqualTo(versionId);
        org.mockito.Mockito.verify(documentRepository)
                .findFirstByStatusOrderByUploadedAtDesc(DocumentLifecycleStatus.READY);
    }
}
