package com.rupesh.rag.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.chunk.spi.ChunkingStrategy;
import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.extraction.service.ParserRouter;
import com.rupesh.rag.indexing.entity.ChunkMetadataRecord;
import com.rupesh.rag.indexing.entity.EmbeddingManifestRecord;
import com.rupesh.rag.indexing.repository.ChunkMetadataRecordRepository;
import com.rupesh.rag.indexing.repository.ChunkRecordRepository;
import com.rupesh.rag.indexing.repository.EmbeddingManifestRecordRepository;
import com.rupesh.rag.indexing.service.EmbeddingProviderRegistry;
import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.entity.ExtractionArtifactRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.ingestion.repository.ExtractionArtifactRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionStageRunRecordRepository;
import com.rupesh.rag.normalization.service.DocumentNormalizationService;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.service.PlatformMetricsRecorder;
import com.rupesh.rag.storage.spi.DocumentStorage;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class IngestionPipelineOrchestratorTest {

    @TempDir
    java.nio.file.Path tempDir;

    @Test
    void processSchedulesRetryWhenStageFailsBeforeMaxRetries() throws Exception {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 1);
        DocumentRecord document = fixture.document(documentId, versionId);
        DocumentVersionRecord version = fixture.version(versionId, documentId);

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/failure.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenThrow(new IllegalStateException("parse failed"));

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.RETRYING);
        assertThat(job.getNextAttemptAt()).isNotNull();
        assertThat(job.getFailureReason()).contains("parse failed");
        assertThat(version.getStatus()).isEqualTo(DocumentVersionStatus.PENDING);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.PROCESSING);
        verify(fixture.metricsRecorder).recordIngestionJob("UPLOAD", "RETRYING", 1);
        verify(fixture.auditEventService).record(
                org.mockito.ArgumentMatchers.eq("INGESTION_RETRY_SCHEDULED"),
                org.mockito.ArgumentMatchers.eq("tenant-a"),
                org.mockito.ArgumentMatchers.eq(documentId),
                org.mockito.ArgumentMatchers.eq(versionId),
                any());
    }

    @Test
    void processMarksTerminalFailureWhenMaxRetriesReached() throws Exception {
        Fixture fixture = new Fixture();
        fixture.properties.getIngestion().setMaxRetries(2);
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 2);
        DocumentRecord document = fixture.document(documentId, versionId);
        DocumentVersionRecord version = fixture.version(versionId, documentId);

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/failure.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenThrow(new IllegalStateException("parse failed"));

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.FAILED);
        assertThat(job.getCompletedAt()).isNotNull();
        assertThat(job.getNextAttemptAt()).isNull();
        assertThat(version.getStatus()).isEqualTo(DocumentVersionStatus.FAILED);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.FAILED);
        verify(fixture.metricsRecorder).recordIngestionJob("UPLOAD", "FAILED", 2);
        verify(fixture.auditEventService).record(
                org.mockito.ArgumentMatchers.eq("INGESTION_FAILED"),
                org.mockito.ArgumentMatchers.eq("tenant-a"),
                org.mockito.ArgumentMatchers.eq(documentId),
                org.mockito.ArgumentMatchers.eq(versionId),
                any());
    }

    @Test
    void processSchedulesRetryWhenOcrStageFails() throws Exception {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 1);
        DocumentRecord document = fixture.document(documentId, versionId);
        DocumentVersionRecord version = fixture.version(versionId, documentId);
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("scan.pdf")
                .mimeType("application/pdf")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(true)
                .fullText("")
                .sections(List.of())
                .metadata(Map.of("parserId", "pdf-parser-v1"))
                .build();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/scan.pdf"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(true);
        when(fixture.parserRouter.runOcr(any(), anyString(), anyString(), any()))
                .thenThrow(new IllegalStateException("ocr failed"));

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.RETRYING);
        assertThat(job.getFailureReason()).contains("ocr failed");
        assertThat(version.getStatus()).isEqualTo(DocumentVersionStatus.PENDING);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.PROCESSING);
        verify(fixture.normalizationService, never()).normalize(any());
        verify(fixture.chunkingStrategy, never()).chunk(any());
        verify(fixture.metricsRecorder).recordIngestionStage(org.mockito.ArgumentMatchers.eq("OCR"), org.mockito.ArgumentMatchers.eq("FAILED"), any());
    }

    @Test
    void processReturnsImmediatelyWhenJobCannotBeClaimed() {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        when(fixture.ingestionLeaseService.claim(jobId)).thenReturn(false);

        fixture.orchestrator.process(jobId);

        verify(fixture.jobRepository, never()).findById(any());
        verify(fixture.metricsRecorder, never()).recordIngestionJob(anyString(), anyString(), anyInt());
    }

    @Test
    void processActivatesVersionOnlyAfterVectorCountValidationPasses() throws Exception {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 0);
        DocumentRecord document = fixture.document(documentId, versionId);
        DocumentVersionRecord version = fixture.version(versionId, documentId);
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.txt")
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText("finance policy")
                .sections(List.of())
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();
        ChunkSlice chunk = ChunkSlice.builder()
                .content("finance policy")
                .sectionTitle("Overview")
                .sectionPath("sample.txt > Overview")
                .contentKind("PROSE")
                .tokenCount(2)
                .pageNumber(1)
                .build();
        EmbeddingProvider provider = embeddingProvider();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/sample.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(false);
        when(fixture.normalizationService.normalize(parsed)).thenReturn(parsed);
        when(fixture.chunkingStrategy.chunk(parsed)).thenReturn(List.of(chunk));
        when(fixture.embeddingProviderRegistry.defaultProvider()).thenReturn(provider);
        doNothing().when(fixture.vectorIndex).ensureCollection(anyString(), anyInt());
        doNothing().when(fixture.vectorIndex).upsert(anyString(), anyList());
        when(fixture.vectorIndex.countDocumentVersion(version.getIndexAlias(), versionId)).thenReturn(1L);

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.COMPLETED);
        assertThat(version.getStatus()).isEqualTo(DocumentVersionStatus.READY);
        assertThat(version.getActivatedAt()).isNotNull();
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.READY);
        assertThat(document.getActiveVersionId()).isEqualTo(versionId);
        verify(fixture.metricsRecorder).recordIngestionStage(org.mockito.ArgumentMatchers.eq("FINALIZATION"), org.mockito.ArgumentMatchers.eq("COMPLETED"), any());
    }

    @Test
    void processSchedulesRetryWhenIndexingFailsAfterPartialChunkPersistence() throws Exception {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 1);
        DocumentRecord document = fixture.document(documentId, versionId);
        DocumentVersionRecord version = fixture.version(versionId, documentId);
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.txt")
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText("finance policy")
                .sections(List.of())
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();
        ChunkSlice firstChunk = ChunkSlice.builder()
                .content("finance")
                .sectionTitle("Overview")
                .sectionPath("sample.txt > Overview")
                .contentKind("PROSE")
                .tokenCount(1)
                .pageNumber(1)
                .build();
        ChunkSlice secondChunk = ChunkSlice.builder()
                .content("policy")
                .sectionTitle("Overview")
                .sectionPath("sample.txt > Overview")
                .contentKind("PROSE")
                .tokenCount(1)
                .pageNumber(1)
                .build();
        EmbeddingProvider provider = embeddingProvider();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/sample.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(false);
        when(fixture.normalizationService.normalize(parsed)).thenReturn(parsed);
        when(fixture.chunkingStrategy.chunk(parsed)).thenReturn(List.of(firstChunk, secondChunk));
        when(fixture.embeddingProviderRegistry.defaultProvider()).thenReturn(provider);
        doNothing().when(fixture.vectorIndex).ensureCollection(anyString(), anyInt());
        doThrow(new IllegalStateException("qdrant upsert failed")).when(fixture.vectorIndex).upsert(anyString(), anyList());

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.RETRYING);
        assertThat(job.getFailureReason()).contains("qdrant upsert failed");
        assertThat(version.getStatus()).isEqualTo(DocumentVersionStatus.PENDING);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.PROCESSING);
        verify(fixture.chunkRepository, org.mockito.Mockito.times(2)).save(any());
        verify(fixture.chunkMetadataRepository, org.mockito.Mockito.times(2)).save(any());
        verify(fixture.vectorIndex).upsert(anyString(), anyList());
        verify(fixture.metricsRecorder).recordIngestionStage(org.mockito.ArgumentMatchers.eq("INDEXING"), org.mockito.ArgumentMatchers.eq("FAILED"), any());
    }

    @Test
    void processSupersedesPreviousActiveVersionWhenNewVersionActivates() throws Exception {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID previousVersionId = UUID.randomUUID();
        UUID newVersionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, newVersionId, 0);
        DocumentRecord document = fixture.document(documentId, previousVersionId);
        document.setActiveVersion(1);
        DocumentVersionRecord newVersion = fixture.version(newVersionId, documentId);
        newVersion.setVersionNumber(2);
        DocumentVersionRecord previousVersion = fixture.version(previousVersionId, documentId);
        previousVersion.setVersionNumber(1);
        previousVersion.setStatus(DocumentVersionStatus.READY);
        previousVersion.setActivatedAt(OffsetDateTime.now().minusDays(1));
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.txt")
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText("finance policy")
                .sections(List.of())
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();
        ChunkSlice chunk = ChunkSlice.builder()
                .content("finance policy")
                .sectionTitle("Overview")
                .sectionPath("sample.txt > Overview")
                .contentKind("PROSE")
                .tokenCount(2)
                .pageNumber(1)
                .build();
        EmbeddingProvider provider = embeddingProvider();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(newVersionId)).thenReturn(Optional.of(newVersion));
        when(fixture.versionRepository.findById(previousVersionId)).thenReturn(Optional.of(previousVersion));
        when(fixture.extractionArtifactRepository.findByDocumentVersionIdOrderByCreatedAtAsc(newVersionId)).thenReturn(List.of());
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/sample.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(false);
        when(fixture.normalizationService.normalize(parsed)).thenReturn(parsed);
        when(fixture.chunkingStrategy.chunk(parsed)).thenReturn(List.of(chunk));
        when(fixture.embeddingProviderRegistry.defaultProvider()).thenReturn(provider);
        doNothing().when(fixture.vectorIndex).ensureCollection(anyString(), anyInt());
        doNothing().when(fixture.vectorIndex).upsert(anyString(), anyList());
        when(fixture.vectorIndex.countDocumentVersion(newVersion.getIndexAlias(), newVersionId)).thenReturn(1L);

        fixture.orchestrator.process(jobId);

        assertThat(previousVersion.getStatus()).isEqualTo(DocumentVersionStatus.SUPERSEDED);
        assertThat(newVersion.getStatus()).isEqualTo(DocumentVersionStatus.READY);
        assertThat(document.getActiveVersion()).isEqualTo(2);
        assertThat(document.getActiveVersionId()).isEqualTo(newVersionId);
    }

    @Test
    void processRetryKeepsDocumentReadyWhenPreviousActiveVersionStillServes() throws Exception {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID previousVersionId = UUID.randomUUID();
        UUID newVersionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, newVersionId, 1);
        job.setJobType("REINDEX");
        DocumentRecord document = fixture.document(documentId, previousVersionId);
        DocumentVersionRecord newVersion = fixture.version(newVersionId, documentId);
        DocumentVersionRecord previousVersion = fixture.version(previousVersionId, documentId);
        previousVersion.setStatus(DocumentVersionStatus.READY);
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.txt")
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText("finance policy")
                .sections(List.of())
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();
        ChunkSlice chunk = ChunkSlice.builder()
                .content("finance policy")
                .sectionTitle("Overview")
                .sectionPath("sample.txt > Overview")
                .contentKind("PROSE")
                .tokenCount(2)
                .pageNumber(1)
                .build();
        EmbeddingProvider provider = embeddingProvider();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(newVersionId)).thenReturn(Optional.of(newVersion));
        when(fixture.versionRepository.findById(previousVersionId)).thenReturn(Optional.of(previousVersion));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/sample.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(false);
        when(fixture.normalizationService.normalize(parsed)).thenReturn(parsed);
        when(fixture.chunkingStrategy.chunk(parsed)).thenReturn(List.of(chunk));
        when(fixture.embeddingProviderRegistry.defaultProvider()).thenReturn(provider);
        doNothing().when(fixture.vectorIndex).ensureCollection(anyString(), anyInt());
        doNothing().when(fixture.vectorIndex).upsert(anyString(), anyList());
        when(fixture.vectorIndex.countDocumentVersion(newVersion.getIndexAlias(), newVersionId)).thenReturn(0L);

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.RETRYING);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.READY);
        assertThat(previousVersion.getStatus()).isEqualTo(DocumentVersionStatus.READY);
        assertThat(document.getActiveVersionId()).isEqualTo(previousVersionId);
    }

    @Test
    void processTerminalReindexFailureKeepsDocumentReadyWhenPreviousActiveVersionStillServes() throws Exception {
        Fixture fixture = new Fixture();
        fixture.properties.getIngestion().setMaxRetries(2);
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID previousVersionId = UUID.randomUUID();
        UUID newVersionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, newVersionId, 2);
        job.setJobType("REINDEX");
        DocumentRecord document = fixture.document(documentId, previousVersionId);
        DocumentVersionRecord newVersion = fixture.version(newVersionId, documentId);
        DocumentVersionRecord previousVersion = fixture.version(previousVersionId, documentId);
        previousVersion.setStatus(DocumentVersionStatus.READY);

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(newVersionId)).thenReturn(Optional.of(newVersion));
        when(fixture.versionRepository.findById(previousVersionId)).thenReturn(Optional.of(previousVersion));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/failure.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenThrow(new IllegalStateException("parse failed"));

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.FAILED);
        assertThat(newVersion.getStatus()).isEqualTo(DocumentVersionStatus.FAILED);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.READY);
        assertThat(document.getActiveVersionId()).isEqualTo(previousVersionId);
        assertThat(previousVersion.getStatus()).isEqualTo(DocumentVersionStatus.READY);
    }

    @Test
    void processResetsPriorVersionArtifactsAndIndexStateBeforeRetrying() throws Exception {
        Fixture fixture = new Fixture(tempDir);
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 1);
        DocumentRecord document = fixture.document(documentId, versionId);
        DocumentVersionRecord version = fixture.version(versionId, documentId);
        Path staleArtifact = tempDir.resolve("stale-artifact.json");
        java.nio.file.Files.writeString(staleArtifact, "{\"stale\":true}");
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.txt")
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText("finance policy")
                .sections(List.of())
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();
        ChunkSlice chunk = ChunkSlice.builder()
                .content("finance policy")
                .sectionTitle("Overview")
                .sectionPath("sample.txt > Overview")
                .contentKind("PROSE")
                .tokenCount(2)
                .pageNumber(1)
                .build();
        EmbeddingProvider provider = embeddingProvider();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.extractionArtifactRepository.findByDocumentVersionIdOrderByCreatedAtAsc(versionId)).thenReturn(List.of(
                ExtractionArtifactRecord.builder()
                        .documentId(documentId)
                        .documentVersionId(versionId)
                        .artifactType("PARSED_DOCUMENT")
                        .artifactPath(staleArtifact.toString())
                        .createdAt(OffsetDateTime.now())
                        .build()));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(tempDir.resolve("sample.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(false);
        when(fixture.normalizationService.normalize(parsed)).thenReturn(parsed);
        when(fixture.chunkingStrategy.chunk(parsed)).thenReturn(List.of(chunk));
        when(fixture.embeddingProviderRegistry.defaultProvider()).thenReturn(provider);
        doNothing().when(fixture.vectorIndex).ensureCollection(anyString(), anyInt());
        doNothing().when(fixture.vectorIndex).upsert(anyString(), anyList());
        when(fixture.vectorIndex.countDocumentVersion(version.getIndexAlias(), versionId)).thenReturn(1L);

        fixture.orchestrator.process(jobId);

        verify(fixture.extractionArtifactRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.embeddingManifestRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.chunkMetadataRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.chunkRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.vectorIndex).deleteDocumentVersion(version.getIndexAlias(), versionId);
        verify(fixture.documentStorage).deleteArtifact(staleArtifact.toString());
    }

    @Test
    void processRetriesWhenVectorCountValidationFails() throws Exception {
        Fixture fixture = new Fixture();
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 1);
        DocumentRecord document = fixture.document(documentId, versionId);
        DocumentVersionRecord version = fixture.version(versionId, documentId);
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.txt")
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText("finance policy")
                .sections(List.of())
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();
        ChunkSlice chunk = ChunkSlice.builder()
                .content("finance policy")
                .sectionTitle("Overview")
                .sectionPath("sample.txt > Overview")
                .contentKind("PROSE")
                .tokenCount(2)
                .pageNumber(1)
                .build();
        EmbeddingProvider provider = embeddingProvider();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(Path.of("C:/tmp/sample.txt"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(false);
        when(fixture.normalizationService.normalize(parsed)).thenReturn(parsed);
        when(fixture.chunkingStrategy.chunk(parsed)).thenReturn(List.of(chunk));
        when(fixture.embeddingProviderRegistry.defaultProvider()).thenReturn(provider);
        doNothing().when(fixture.vectorIndex).ensureCollection(anyString(), anyInt());
        doNothing().when(fixture.vectorIndex).upsert(anyString(), anyList());
        when(fixture.vectorIndex.countDocumentVersion(version.getIndexAlias(), versionId)).thenReturn(0L);

        fixture.orchestrator.process(jobId);

        assertThat(job.getStatus()).isEqualTo(IngestionJobStatus.RETRYING);
        assertThat(job.getFailureReason()).contains("Indexed chunk count mismatch");
        assertThat(version.getStatus()).isEqualTo(DocumentVersionStatus.PENDING);
        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.PROCESSING);
        assertThat(version.getActivatedAt()).isNull();
        verify(fixture.metricsRecorder).recordIngestionStage(org.mockito.ArgumentMatchers.eq("FINALIZATION"), org.mockito.ArgumentMatchers.eq("FAILED"), any());
    }

    @Test
    void processPropagatesDocumentAndOcrMetadataAcrossArtifactsAndIndexes() throws Exception {
        Fixture fixture = new Fixture(tempDir);
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        IngestionJobRecord job = fixture.job(jobId, documentId, versionId, 0);
        DocumentRecord document = fixture.document(documentId, versionId);
        document.setSourceMetadataJson("""
                {"sourceUri":"s3://tenant-a/policies/sample.pdf","author":"Alice","createdTime":"2026-01-10T11:30:00Z"}
                """);

        DocumentVersionRecord version = fixture.version(versionId, documentId);
        version.setMetadataJson("""
                {"indexVersion":"v2","parserRelease":"2026.07"}
                """);

        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.pdf")
                .mimeType("application/pdf")
                .languageCode("en")
                .pageCount(2)
                .ocrSuggested(false)
                .fullText("policy text with extracted image text")
                .sections(List.of(
                        ParsedSection.builder()
                                .sectionTitle("Overview")
                                .subsectionTitle("Image OCR")
                                .sectionPath("sample.pdf > Overview > Image OCR")
                                .pageNumber(1)
                                .contentKind("PROSE")
                                .content("policy text")
                                .metadata(Map.of(
                                        "ocrConfidence", 0.91d,
                                        "ocrSourceKind", "EMBEDDED_IMAGE"))
                                .build()))
                .metadata(Map.of(
                        "parserId", "pdf-parser-v3",
                        "ocrApplied", true,
                        "ocrProvider", "tesseract-cli",
                        "ocrLanguage", "eng",
                        "ocrPageCount", 2,
                        "ocrNonBlankPageCount", 1,
                        "ocrDurationHint", "PT2S",
                        "ocrSourceKind", "EMBEDDED_IMAGE"))
                .build();
        ChunkSlice chunk = ChunkSlice.builder()
                .content("policy text")
                .sectionTitle("Overview")
                .subsectionTitle("Image OCR")
                .sectionPath("sample.pdf > Overview > Image OCR")
                .contentKind("PROSE")
                .tokenCount(2)
                .pageNumber(1)
                .build();
        EmbeddingProvider provider = embeddingProvider();

        when(fixture.jobRepository.claimJob(any(), any(), anyList(), any(), any(), anyString(), any())).thenReturn(1);
        when(fixture.jobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findById(versionId)).thenReturn(Optional.of(version));
        when(fixture.documentStorage.resolve(anyString())).thenReturn(tempDir.resolve("sample.pdf"));
        when(fixture.parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsed);
        when(fixture.parserRouter.shouldRunOcr(parsed)).thenReturn(false);
        when(fixture.normalizationService.normalize(parsed)).thenReturn(parsed);
        when(fixture.chunkingStrategy.chunk(parsed)).thenReturn(List.of(chunk));
        when(fixture.embeddingProviderRegistry.defaultProvider()).thenReturn(provider);
        doNothing().when(fixture.vectorIndex).ensureCollection(anyString(), anyInt());
        doNothing().when(fixture.vectorIndex).upsert(anyString(), anyList());
        when(fixture.vectorIndex.countDocumentVersion(version.getIndexAlias(), versionId)).thenReturn(1L);
        when(fixture.extractionArtifactRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(fixture.chunkMetadataRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(fixture.embeddingManifestRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        fixture.orchestrator.process(jobId);

        ArgumentCaptor<ExtractionArtifactRecord> artifactCaptor = ArgumentCaptor.forClass(ExtractionArtifactRecord.class);
        ArgumentCaptor<ChunkMetadataRecord> chunkMetadataCaptor = ArgumentCaptor.forClass(ChunkMetadataRecord.class);
        ArgumentCaptor<EmbeddingManifestRecord> embeddingManifestCaptor = ArgumentCaptor.forClass(EmbeddingManifestRecord.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<VectorIndex.VectorIndexRecord>> vectorRecordsCaptor = ArgumentCaptor.forClass((Class) List.class);

        verify(fixture.extractionArtifactRepository, org.mockito.Mockito.atLeastOnce()).save(artifactCaptor.capture());
        verify(fixture.chunkMetadataRepository).save(chunkMetadataCaptor.capture());
        verify(fixture.embeddingManifestRepository).save(embeddingManifestCaptor.capture());
        verify(fixture.vectorIndex).upsert(org.mockito.ArgumentMatchers.eq(version.getIndexAlias()), vectorRecordsCaptor.capture());

        ExtractionArtifactRecord parsedArtifact = artifactCaptor.getAllValues().stream()
                .filter(record -> "PARSED_DOCUMENT".equals(record.getArtifactType()))
                .findFirst()
                .orElseThrow();
        Map<String, Object> artifactMetadata = fixture.readJsonMap(parsedArtifact.getMetadataJson());
        assertThat(artifactMetadata).containsEntry("artifactType", "PARSED_DOCUMENT");
        assertThat(artifactMetadata).containsEntry("languageCode", "en");
        assertThat(artifactMetadata).containsEntry("pageCount", 2);
        assertThat((Map<String, Object>) artifactMetadata.get("sourceMetadata"))
                .containsEntry("sourceUri", "s3://tenant-a/policies/sample.pdf")
                .containsEntry("author", "Alice")
                .containsEntry("indexVersion", "v2");
        assertThat((Map<String, Object>) artifactMetadata.get("ocrMetadata"))
                .containsEntry("ocrApplied", true)
                .containsEntry("ocrProvider", "tesseract-cli")
                .containsEntry("ocrSourceKind", "EMBEDDED_IMAGE");

        ChunkMetadataRecord chunkMetadata = chunkMetadataCaptor.getValue();
        Map<String, Object> chunkMetadataJson = fixture.readJsonMap(chunkMetadata.getMetadataJson());
        assertThat(chunkMetadataJson).containsEntry("sourceUri", "s3://tenant-a/policies/sample.pdf");
        assertThat(chunkMetadataJson).containsEntry("author", "Alice");
        assertThat(chunkMetadataJson).containsEntry("ocrApplied", true);
        assertThat(chunkMetadataJson).containsEntry("ocrProvider", "tesseract-cli");
        assertThat(chunkMetadataJson).containsEntry("aclRestricted", false);
        assertThat((List<?>) chunkMetadataJson.get("aclTags")).isEmpty();
        assertThat((Map<String, Object>) chunkMetadataJson.get("ocrMetadata"))
                .containsEntry("ocrConfidenceCount", 1);

        EmbeddingManifestRecord embeddingManifest = embeddingManifestCaptor.getValue();
        Map<String, Object> manifestMetadata = fixture.readJsonMap(embeddingManifest.getMetadataJson());
        assertThat(manifestMetadata).containsEntry("tenantId", "tenant-a");
        assertThat(manifestMetadata).containsEntry("activeParserVersion", "pdf-parser-v3");
        assertThat(manifestMetadata).containsEntry("languageCode", "en");
        assertThat((Map<String, Object>) manifestMetadata.get("sourceMetadata"))
                .containsEntry("sourceUri", "s3://tenant-a/policies/sample.pdf")
                .containsEntry("parserRelease", "2026.07");
        assertThat((Map<String, Object>) manifestMetadata.get("ocrMetadata"))
                .containsEntry("ocrProvider", "tesseract-cli");

        VectorIndex.VectorIndexRecord vectorRecord = vectorRecordsCaptor.getValue().getFirst();
        assertThat(vectorRecord.payload())
                .containsEntry("tenantId", "tenant-a")
                .containsEntry("documentId", documentId.toString())
                .containsEntry("documentVersionId", versionId.toString())
                .containsEntry("embeddingModel", "test-embedding");
        assertThat(vectorRecord.payload()).containsEntry("aclRestricted", false);
        assertThat((List<?>) vectorRecord.payload().get("aclTags")).isEmpty();
        assertThat(vectorRecord.payload())
                .doesNotContainKeys("content", "sourceUri", "author", "ocrProvider", "ocrConfidenceSummary");
    }

    private static EmbeddingProvider embeddingProvider() {
        return new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "ollama";
            }

            @Override
            public String modelId() {
                return "test-embedding";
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

    @SuppressWarnings("unchecked")
    private static final class Fixture {
        private final IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        private final DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        private final DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        private final IngestionStageRunRecordRepository stageRepository = mock(IngestionStageRunRecordRepository.class);
        private final ExtractionArtifactRecordRepository extractionArtifactRepository = mock(ExtractionArtifactRecordRepository.class);
        private final DocumentStorage documentStorage = mock(DocumentStorage.class);
        private final ParserRouter parserRouter = mock(ParserRouter.class);
        private final DocumentNormalizationService normalizationService = mock(DocumentNormalizationService.class);
        private final ChunkingStrategy chunkingStrategy = mock(ChunkingStrategy.class);
        private final EmbeddingProviderRegistry embeddingProviderRegistry = mock(EmbeddingProviderRegistry.class);
        private final VectorIndex vectorIndex = mock(VectorIndex.class);
        private final ChunkRecordRepository chunkRepository = mock(ChunkRecordRepository.class);
        private final ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        private final EmbeddingManifestRecordRepository embeddingManifestRepository = mock(EmbeddingManifestRecordRepository.class);
        private final EnterpriseRagProperties properties = new EnterpriseRagProperties();
        private final ObjectMapper objectMapper = new ObjectMapper();
        private final AuditEventService auditEventService = mock(AuditEventService.class);
        private final PlatformMetricsRecorder metricsRecorder = mock(PlatformMetricsRecorder.class);
        private final IngestionLeaseService ingestionLeaseService = mock(IngestionLeaseService.class);
        private final IngestionPipelineOrchestrator orchestrator;

        private Fixture() {
            this(null);
        }

        private Fixture(Path artifactDir) {
            properties.getIngestion().setAsyncEnabled(false);
            properties.getIngestion().setMaxRetries(3);
            if (artifactDir != null) {
                properties.getStorage().setArtifactPath(artifactDir.toString());
            }
            PlatformTransactionManager transactionManager = new PlatformTransactionManager() {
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
            };
            TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
            when(stageRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            doNothing().when(metricsRecorder).recordIngestionStage(anyString(), anyString(), any());
            doNothing().when(metricsRecorder).recordIngestionJob(anyString(), anyString(), anyInt());
            when(ingestionLeaseService.renew(any(), any())).thenReturn(true);
            when(ingestionLeaseService.isActive(any())).thenReturn(true);
            when(ingestionLeaseService.claim(any())).thenReturn(true);
            orchestrator = new IngestionPipelineOrchestrator(
                    jobRepository,
                    documentRepository,
                    versionRepository,
                    stageRepository,
                    extractionArtifactRepository,
                    documentStorage,
                    parserRouter,
                    normalizationService,
                    chunkingStrategy,
                    embeddingProviderRegistry,
                    vectorIndex,
                    chunkRepository,
                    chunkMetadataRepository,
                    embeddingManifestRepository,
                    properties,
                    objectMapper,
                    new SyncTaskExecutor(),
                    transactionTemplate,
                    auditEventService,
                    metricsRecorder,
                    ingestionLeaseService);
        }

        private Map<String, Object> readJsonMap(String json) throws Exception {
            return objectMapper.readValue(json, Map.class);
        }

        private IngestionJobRecord job(UUID jobId, UUID documentId, UUID versionId, int attemptCount) {
            return IngestionJobRecord.builder()
                    .id(jobId)
                    .documentId(documentId)
                    .documentVersionId(versionId)
                    .jobType("UPLOAD")
                    .status(IngestionJobStatus.RUNNING)
                    .attemptCount(attemptCount)
                    .progressPercent(0)
                    .leaseOwner("worker-test")
                    .leaseExpiresAt(OffsetDateTime.now().plusMinutes(15))
                    .heartbeatAt(OffsetDateTime.now())
                    .executionEpoch(1L)
                    .createdAt(OffsetDateTime.now())
                    .build();
        }

        private DocumentRecord document(UUID documentId, UUID versionId) {
            return DocumentRecord.builder()
                    .id(documentId)
                    .tenantId("tenant-a")
                    .fileName("sample.txt")
                    .sha256Hash("hash")
                    .storagePath("uploads/sample.txt")
                    .fileSize(42L)
                    .mimeType("text/plain")
                    .status(DocumentLifecycleStatus.PROCESSING)
                    .activeVersion(1)
                    .activeVersionId(versionId)
                    .uploadedAt(OffsetDateTime.now())
                    .accessTagsJson("[\"tenant-a\"]")
                    .sourceMetadataJson("{}")
                    .build();
        }

        private DocumentVersionRecord version(UUID versionId, UUID documentId) {
            return DocumentVersionRecord.builder()
                    .id(versionId)
                    .documentId(documentId)
                    .versionNumber(1)
                    .status(DocumentVersionStatus.PROCESSING)
                    .parserVersion("pending")
                    .embeddingModel("embed")
                    .indexAlias("rag_chunks_test_v1")
                    .createdAt(OffsetDateTime.now())
                    .metadataJson("{}")
                    .build();
        }
    }
}
