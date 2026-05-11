package com.rupesh.rag.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.common.exception.QuotaExceededException;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.indexing.service.EmbeddingProviderRegistry;
import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.repository.TenantUsageRecordRepository;
import com.rupesh.rag.storage.spi.DocumentStorage;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class DocumentCommandServiceTest {

    @Test
    void indexAliasUsesDocumentAndVersionForIsolation() {
        UUID documentId = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");

        String alias = DocumentCommandService.indexAliasFor(documentId, 3);

        assertThat(alias).isEqualTo("rag_chunks_0123456789abcdef0123456789abcdef_v3");
    }

    @Test
    void uploadAlwaysPersistsTenantAclTagAlongsideRequestedAccessTags() throws Exception {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentStorage documentStorage = mock(DocumentStorage.class);
        IngestionPipelineOrchestrator orchestrator = mock(IngestionPipelineOrchestrator.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        TenantResolutionService tenantResolutionService = mock(TenantResolutionService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        ObjectMapper objectMapper = new ObjectMapper();
        AuditEventService auditEventService = mock(AuditEventService.class);

        DocumentCommandService service = new DocumentCommandService(
                documentRepository,
                versionRepository,
                jobRepository,
                documentStorage,
                orchestrator,
                embeddingProviderRegistry,
                tenantResolutionService,
                properties,
                objectMapper,
                auditEventService,
                quotaRepository(),
                transactionTemplate());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "policy.txt",
                "text/plain",
                "enterprise rag policy".getBytes(StandardCharsets.UTF_8));
        EmbeddingProvider embeddingProvider = embeddingProvider("provider-embed-v1");

        when(tenantResolutionService.resolve("tenant-a")).thenReturn("tenant-a");
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(documentRepository.findByTenantIdAndSha256Hash(anyString(), anyString())).thenReturn(java.util.Optional.empty());
        when(documentStorage.store(anyString(), any())).thenReturn(new DocumentStorage.StoredDocument("uploads/tenant-a/policy.txt", 21L));
        when(documentRepository.save(any(DocumentRecord.class))).thenAnswer(invocation -> {
            DocumentRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                record.setId(UUID.randomUUID());
            }
            if (record.getStatus() == null) {
                record.setStatus(DocumentLifecycleStatus.RECEIVED);
            }
            if (record.getUploadedAt() == null) {
                record.setUploadedAt(OffsetDateTime.now());
            }
            return record;
        });
        when(versionRepository.save(any(DocumentVersionRecord.class))).thenAnswer(invocation -> {
            DocumentVersionRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                record.setId(UUID.randomUUID());
            }
            if (record.getStatus() == null) {
                record.setStatus(DocumentVersionStatus.PENDING);
            }
            if (record.getCreatedAt() == null) {
                record.setCreatedAt(OffsetDateTime.now());
            }
            return record;
        });
        when(jobRepository.save(any(IngestionJobRecord.class))).thenAnswer(invocation -> {
            IngestionJobRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                record.setId(UUID.randomUUID());
            }
            if (record.getStatus() == null) {
                record.setStatus(IngestionJobStatus.QUEUED);
            }
            if (record.getCreatedAt() == null) {
                record.setCreatedAt(OffsetDateTime.now());
            }
            return record;
        });
        doNothing().when(orchestrator).submit(any(UUID.class));

        service.upload(
                file,
                "tenant-a",
                "s3://tenant-a/policy.txt",
                "finance,legal",
                "{\"author\":\"Alice\"}");

        ArgumentCaptor<DocumentRecord> documentCaptor = ArgumentCaptor.forClass(DocumentRecord.class);
        org.mockito.Mockito.verify(documentRepository, org.mockito.Mockito.atLeastOnce()).save(documentCaptor.capture());
        DocumentRecord persisted = documentCaptor.getAllValues().getFirst();
        java.util.List<String> persistedAccessTags = objectMapper.readValue(
                persisted.getAccessTagsJson(),
                objectMapper.getTypeFactory().constructCollectionType(java.util.List.class, String.class));
        Map<String, Object> persistedSourceMetadata = objectMapper.readValue(persisted.getSourceMetadataJson(), Map.class);

        assertThat(persistedAccessTags).containsExactly("tenant-a", "finance", "legal");
        assertThat(persistedSourceMetadata)
                .containsEntry("sourceUri", "s3://tenant-a/policy.txt")
                .containsEntry("author", "Alice");
    }

    @Test
    void reindexUsesActiveEmbeddingProviderAndPreservesSourceMetadata() throws Exception {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentStorage documentStorage = mock(DocumentStorage.class);
        IngestionPipelineOrchestrator orchestrator = mock(IngestionPipelineOrchestrator.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        TenantResolutionService tenantResolutionService = mock(TenantResolutionService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        ObjectMapper objectMapper = new ObjectMapper();
        AuditEventService auditEventService = mock(AuditEventService.class);

        DocumentCommandService service = new DocumentCommandService(
                documentRepository,
                versionRepository,
                jobRepository,
                documentStorage,
                orchestrator,
                embeddingProviderRegistry,
                tenantResolutionService,
                properties,
                objectMapper,
                auditEventService,
                quotaRepository(),
                transactionTemplate());

        UUID documentId = UUID.randomUUID();
        UUID activeVersionId = UUID.randomUUID();
        DocumentRecord document = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("policy.txt")
                .sha256Hash("hash")
                .storagePath("uploads/tenant-a/policy.txt")
                .fileSize(21L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.READY)
                .activeVersion(3)
                .activeVersionId(activeVersionId)
                .uploadedAt(OffsetDateTime.now())
                .sourceMetadataJson("{\"sourceUri\":\"s3://tenant-a/policy.txt\",\"author\":\"Alice\"}")
                .accessTagsJson("[\"tenant-a\",\"finance\"]")
                .build();
        EmbeddingProvider embeddingProvider = embeddingProvider("provider-embed-v2");

        when(documentRepository.findByIdForUpdate(documentId)).thenReturn(java.util.Optional.of(document));
        when(tenantResolutionService.resolve("tenant-a")).thenReturn("tenant-a");
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(versionRepository.save(any(DocumentVersionRecord.class))).thenAnswer(invocation -> {
            DocumentVersionRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                record.setId(UUID.randomUUID());
            }
            return record;
        });
        when(jobRepository.save(any(IngestionJobRecord.class))).thenAnswer(invocation -> {
            IngestionJobRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                record.setId(UUID.randomUUID());
            }
            return record;
        });
        doNothing().when(orchestrator).submit(any(UUID.class));

        service.reindex(documentId, "tenant-a");

        ArgumentCaptor<DocumentVersionRecord> versionCaptor = ArgumentCaptor.forClass(DocumentVersionRecord.class);
        verify(versionRepository).save(versionCaptor.capture());
        DocumentVersionRecord persistedVersion = versionCaptor.getValue();
        Map<String, Object> versionMetadata = objectMapper.readValue(persistedVersion.getMetadataJson(), Map.class);

        assertThat(persistedVersion.getVersionNumber()).isEqualTo(4);
        assertThat(persistedVersion.getEmbeddingModel()).isEqualTo("provider-embed-v2");
        assertThat(versionMetadata)
                .containsEntry("sourceUri", "s3://tenant-a/policy.txt")
                .containsEntry("author", "Alice")
                .containsEntry("reindexRequestedByTenant", "tenant-a");
        assertThat(versionMetadata).containsKey("reindexRequestedAt");
    }

    @Test
    void uploadRejectsWhenTenantDocumentQuotaWouldBeExceeded() throws Exception {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentStorage documentStorage = mock(DocumentStorage.class);
        IngestionPipelineOrchestrator orchestrator = mock(IngestionPipelineOrchestrator.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        TenantResolutionService tenantResolutionService = mock(TenantResolutionService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getTenants().getDefaultLimits().setMaxDocuments(0);
        ObjectMapper objectMapper = new ObjectMapper();
        AuditEventService auditEventService = mock(AuditEventService.class);

        DocumentCommandService service = new DocumentCommandService(
                documentRepository,
                versionRepository,
                jobRepository,
                documentStorage,
                orchestrator,
                embeddingProviderRegistry,
                tenantResolutionService,
                properties,
                objectMapper,
                auditEventService,
                quotaRepository(),
                transactionTemplate());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "policy.txt",
                "text/plain",
                "enterprise rag policy".getBytes(StandardCharsets.UTF_8));

        when(tenantResolutionService.resolve("tenant-a")).thenReturn("tenant-a");
        when(documentRepository.findByTenantIdAndSha256Hash(anyString(), anyString())).thenReturn(java.util.Optional.empty());
        when(documentRepository.countByTenantId("tenant-a")).thenReturn(1L);

        assertThatThrownBy(() -> service.upload(file, "tenant-a", null, null, null))
                .isInstanceOf(QuotaExceededException.class)
                .hasMessageContaining("Document or storage quota exceeded");

        verify(documentStorage, never()).store(anyString(), any());
    }

    @Test
    void uploadRejectsWhenTenantStorageQuotaWouldBeExceeded() throws Exception {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentStorage documentStorage = mock(DocumentStorage.class);
        IngestionPipelineOrchestrator orchestrator = mock(IngestionPipelineOrchestrator.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        TenantResolutionService tenantResolutionService = mock(TenantResolutionService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getTenants().getDefaultLimits().setMaxTotalBytes(10L);
        ObjectMapper objectMapper = new ObjectMapper();
        AuditEventService auditEventService = mock(AuditEventService.class);

        DocumentCommandService service = new DocumentCommandService(
                documentRepository,
                versionRepository,
                jobRepository,
                documentStorage,
                orchestrator,
                embeddingProviderRegistry,
                tenantResolutionService,
                properties,
                objectMapper,
                auditEventService,
                quotaRepository(),
                transactionTemplate());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "policy.txt",
                "text/plain",
                "enterprise rag policy".getBytes(StandardCharsets.UTF_8));

        when(tenantResolutionService.resolve("tenant-a")).thenReturn("tenant-a");
        when(documentRepository.findByTenantIdAndSha256Hash(anyString(), anyString())).thenReturn(java.util.Optional.empty());
        when(documentRepository.countByTenantId("tenant-a")).thenReturn(0L);
        when(documentRepository.sumFileSizeByTenantId("tenant-a")).thenReturn(5L);

        assertThatThrownBy(() -> service.upload(file, "tenant-a", null, null, null))
                .isInstanceOf(QuotaExceededException.class)
                .hasMessageContaining("Document or storage quota exceeded");

        verify(documentStorage, never()).store(anyString(), any());
    }

    @Test
    void uploadRejectsWhenAccessTagsExceedConfiguredLimit() throws Exception {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentStorage documentStorage = mock(DocumentStorage.class);
        IngestionPipelineOrchestrator orchestrator = mock(IngestionPipelineOrchestrator.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        TenantResolutionService tenantResolutionService = mock(TenantResolutionService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getTenants().getDefaultLimits().setMaxAccessTagsPerDocument(2);
        ObjectMapper objectMapper = new ObjectMapper();
        AuditEventService auditEventService = mock(AuditEventService.class);

        DocumentCommandService service = new DocumentCommandService(
                documentRepository,
                versionRepository,
                jobRepository,
                documentStorage,
                orchestrator,
                embeddingProviderRegistry,
                tenantResolutionService,
                properties,
                objectMapper,
                auditEventService,
                quotaRepository(),
                transactionTemplate());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "policy.txt",
                "text/plain",
                "enterprise rag policy".getBytes(StandardCharsets.UTF_8));

        when(tenantResolutionService.resolve("tenant-a")).thenReturn("tenant-a");
        when(documentRepository.findByTenantIdAndSha256Hash(anyString(), anyString())).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> service.upload(file, "tenant-a", null, "finance,legal", null))
                .isInstanceOf(QuotaExceededException.class)
                .hasMessageContaining("maximum 2 tags per document");

        verify(documentStorage, never()).store(anyString(), any());
    }

    @Test
    void duplicateFailedUploadQueuesReindexInsteadOfReturningDeadEnd() throws Exception {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentStorage documentStorage = mock(DocumentStorage.class);
        IngestionPipelineOrchestrator orchestrator = mock(IngestionPipelineOrchestrator.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        TenantResolutionService tenantResolutionService = mock(TenantResolutionService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        ObjectMapper objectMapper = new ObjectMapper();
        AuditEventService auditEventService = mock(AuditEventService.class);

        DocumentCommandService service = new DocumentCommandService(
                documentRepository,
                versionRepository,
                jobRepository,
                documentStorage,
                orchestrator,
                embeddingProviderRegistry,
                tenantResolutionService,
                properties,
                objectMapper,
                auditEventService,
                quotaRepository(),
                transactionTemplate());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "policy.txt",
                "text/plain",
                "enterprise rag policy".getBytes(StandardCharsets.UTF_8));
        UUID documentId = UUID.randomUUID();
        UUID failedVersionId = UUID.randomUUID();
        DocumentRecord existing = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("policy.txt")
                .sha256Hash("hash")
                .storagePath("uploads/tenant-a/policy.txt")
                .fileSize(21L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.FAILED)
                .activeVersion(1)
                .activeVersionId(failedVersionId)
                .uploadedAt(OffsetDateTime.now())
                .sourceMetadataJson("{\"sourceUri\":\"s3://tenant-a/policy.txt\"}")
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentVersionRecord failedVersion = DocumentVersionRecord.builder()
                .id(failedVersionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.FAILED)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed-v1")
                .indexAlias(DocumentCommandService.indexAliasFor(documentId, 1))
                .createdAt(OffsetDateTime.now())
                .metadataJson("{\"sourceUri\":\"s3://tenant-a/policy.txt\"}")
                .build();
        EmbeddingProvider embeddingProvider = embeddingProvider("provider-embed-v2");

        when(tenantResolutionService.resolve("tenant-a")).thenReturn("tenant-a");
        when(documentRepository.findByTenantIdAndSha256Hash(anyString(), anyString())).thenReturn(java.util.Optional.of(existing));
        when(documentRepository.findById(documentId)).thenReturn(java.util.Optional.of(existing));
        when(documentRepository.findByIdForUpdate(documentId)).thenReturn(java.util.Optional.of(existing));
        when(versionRepository.findById(failedVersionId)).thenReturn(java.util.Optional.of(failedVersion));
        when(jobRepository.findFirstByDocumentIdOrderByCreatedAtDesc(documentId)).thenReturn(java.util.Optional.of(
                IngestionJobRecord.builder()
                        .documentId(documentId)
                        .documentVersionId(failedVersionId)
                        .jobType("UPLOAD")
                        .status(IngestionJobStatus.FAILED)
                        .createdAt(OffsetDateTime.now())
                        .build()));
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(embeddingProvider);
        when(versionRepository.save(any(DocumentVersionRecord.class))).thenAnswer(invocation -> {
            DocumentVersionRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                record.setId(UUID.randomUUID());
            }
            return record;
        });
        when(jobRepository.save(any(IngestionJobRecord.class))).thenAnswer(invocation -> {
            IngestionJobRecord record = invocation.getArgument(0);
            if (record.getId() == null) {
                record.setId(UUID.randomUUID());
            }
            return record;
        });
        doNothing().when(orchestrator).submit(any(UUID.class));

        var response = service.upload(file, "tenant-a", null, null, null);

        assertThat(response.getDocumentId()).isEqualTo(documentId);
        assertThat(response.getIngestionJobId()).isNotNull();
        assertThat(response.getStatus()).isEqualTo("QUEUED");
        verify(documentStorage, never()).store(anyString(), any());
        verify(versionRepository).save(any(DocumentVersionRecord.class));
        verify(jobRepository).save(any(IngestionJobRecord.class));
    }

    @Test
    void duplicateInFlightUploadReturnsExistingJobStatus() throws Exception {
        DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        DocumentStorage documentStorage = mock(DocumentStorage.class);
        IngestionPipelineOrchestrator orchestrator = mock(IngestionPipelineOrchestrator.class);
        EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        TenantResolutionService tenantResolutionService = mock(TenantResolutionService.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        ObjectMapper objectMapper = new ObjectMapper();
        AuditEventService auditEventService = mock(AuditEventService.class);

        DocumentCommandService service = new DocumentCommandService(
                documentRepository,
                versionRepository,
                jobRepository,
                documentStorage,
                orchestrator,
                embeddingProviderRegistry,
                tenantResolutionService,
                properties,
                objectMapper,
                auditEventService,
                quotaRepository(),
                transactionTemplate());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "policy.txt",
                "text/plain",
                "enterprise rag policy".getBytes(StandardCharsets.UTF_8));
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        DocumentRecord existing = DocumentRecord.builder()
                .id(documentId)
                .tenantId("tenant-a")
                .fileName("policy.txt")
                .sha256Hash("hash")
                .storagePath("uploads/tenant-a/policy.txt")
                .fileSize(21L)
                .mimeType("text/plain")
                .status(DocumentLifecycleStatus.PROCESSING)
                .activeVersion(1)
                .activeVersionId(versionId)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson("[\"tenant-a\"]")
                .build();
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .status(DocumentVersionStatus.PROCESSING)
                .parserVersion("txt-parser-v1")
                .embeddingModel("embed-v1")
                .indexAlias(DocumentCommandService.indexAliasFor(documentId, 1))
                .createdAt(OffsetDateTime.now())
                .build();
        IngestionJobRecord latestJob = IngestionJobRecord.builder()
                .id(jobId)
                .documentId(documentId)
                .documentVersionId(versionId)
                .jobType("UPLOAD")
                .status(IngestionJobStatus.RUNNING)
                .createdAt(OffsetDateTime.now())
                .build();

        when(tenantResolutionService.resolve("tenant-a")).thenReturn("tenant-a");
        when(documentRepository.findByTenantIdAndSha256Hash(anyString(), anyString())).thenReturn(java.util.Optional.of(existing));
        when(versionRepository.findById(versionId)).thenReturn(java.util.Optional.of(version));
        when(jobRepository.findFirstByDocumentIdOrderByCreatedAtDesc(documentId)).thenReturn(java.util.Optional.of(latestJob));

        var response = service.upload(file, "tenant-a", null, null, null);

        assertThat(response.getDocumentId()).isEqualTo(documentId);
        assertThat(response.getVersionId()).isEqualTo(versionId);
        assertThat(response.getIngestionJobId()).isEqualTo(jobId);
        assertThat(response.getStatus()).isEqualTo("RUNNING");
        verify(documentStorage, never()).store(anyString(), any());
        verify(versionRepository, never()).save(any(DocumentVersionRecord.class));
        verify(jobRepository, never()).save(any(IngestionJobRecord.class));
    }

    private static EmbeddingProvider embeddingProvider(String modelId) {
        return new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "test";
            }

            @Override
            public String modelId() {
                return modelId;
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
    }

    private static TenantUsageRecordRepository quotaRepository() {
        TenantUsageRecordRepository repository = mock(TenantUsageRecordRepository.class);
        when(repository.tryReserve(anyString(), anyLong(), anyLong(), anyLong(), any()))
                .thenAnswer(invocation -> {
                    long bytes = invocation.getArgument(1);
                    long maxDocuments = invocation.getArgument(2);
                    long maxStorageBytes = invocation.getArgument(3);
                    return maxDocuments > 0 && bytes <= maxStorageBytes ? 1 : 0;
                });
        when(repository.releaseReservation(anyString(), anyLong(), any())).thenReturn(1);
        return repository;
    }

    private static TransactionTemplate transactionTemplate() {
        return new TransactionTemplate(new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        });
    }
}
