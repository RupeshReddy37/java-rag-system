package com.rupesh.rag.ingestion.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.chunk.spi.ChunkingStrategy;
import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.service.ParserRouter;
import com.rupesh.rag.indexing.entity.ChunkMetadataRecord;
import com.rupesh.rag.indexing.entity.ChunkRecord;
import com.rupesh.rag.indexing.repository.ChunkMetadataRecordRepository;
import com.rupesh.rag.indexing.repository.ChunkRecordRepository;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.indexing.service.EmbeddingProviderRegistry;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.entity.ExtractionArtifactRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.entity.IngestionStageRunRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.model.IngestionStageType;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.ingestion.repository.ExtractionArtifactRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionStageRunRecordRepository;
import com.rupesh.rag.indexing.entity.EmbeddingManifestRecord;
import com.rupesh.rag.indexing.repository.EmbeddingManifestRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.PlatformMetricsRecorder;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.normalization.service.DocumentNormalizationService;
import com.rupesh.rag.storage.spi.DocumentStorage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class IngestionPipelineOrchestrator {

    private final IngestionJobRecordRepository jobRepository;
    private final DocumentRecordRepository documentRepository;
    private final DocumentVersionRecordRepository versionRepository;
    private final IngestionStageRunRecordRepository stageRepository;
    private final ExtractionArtifactRecordRepository extractionArtifactRepository;
    private final DocumentStorage documentStorage;
    private final ParserRouter parserRouter;
    private final DocumentNormalizationService normalizationService;
    private final ChunkingStrategy chunkingStrategy;
    private final EmbeddingProviderRegistry embeddingProviderRegistry;
    private final VectorIndex vectorIndex;
    private final ChunkRecordRepository chunkRepository;
    private final ChunkMetadataRecordRepository chunkMetadataRepository;
    private final EmbeddingManifestRecordRepository embeddingManifestRepository;
    private final EnterpriseRagProperties properties;
    private final ObjectMapper objectMapper;
    private final TaskExecutor taskExecutor;
    private final TransactionTemplate transactionTemplate;
    private final AuditEventService auditEventService;
    private final PlatformMetricsRecorder metricsRecorder;
    private final IngestionLeaseService ingestionLeaseService;
    private final ScheduledExecutorService leaseHeartbeatExecutor = Executors.newScheduledThreadPool(
            2,
            Thread.ofPlatform().name("ingestion-lease-heartbeat-", 0).daemon(true).factory());

    public void submit(UUID jobId) {
        if (properties.getIngestion().isAsyncEnabled()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            taskExecutor.execute(() -> process(jobId));
        } else {
            process(jobId);
        }
    }

    public void submitClaimed(UUID jobId) {
        if (properties.getIngestion().isAsyncEnabled()) {
            taskExecutor.execute(() -> processClaimed(jobId));
        } else {
            processClaimed(jobId);
        }
    }

    public void process(UUID jobId) {
        process(jobId, false);
    }

    private void processClaimed(UUID jobId) {
        process(jobId, true);
    }

    private void process(UUID jobId, boolean alreadyClaimed) {
        if (!alreadyClaimed && !ingestionLeaseService.claim(jobId)) {
            return;
        }
        PipelineContext context = preparePipeline(jobId);
        if (context == null) {
            return;
        }
        IngestionJobRecord job = context.job();
        DocumentRecord document = context.document();
        DocumentVersionRecord version = context.version();
        try {
            cleanupStaleExternalState(context);
            Path path = documentStorage.resolve(document.getStoragePath());
            ParsedDocument parsed = runStage(job, IngestionStageType.PARSING,
                    () -> parserRouter.parse(path, document.getFileName(), document.getMimeType()));
            persistArtifact(document, version, parsed);
            ParsedDocument ocrReady = parsed;
            if (parserRouter.shouldRunOcr(parsed)) {
                ocrReady = runStage(job, IngestionStageType.OCR,
                        () -> parserRouter.runOcr(path, document.getFileName(), document.getMimeType(), parsed));
                persistArtifact(document, version, ocrReady, "OCR_DOCUMENT");
            }
            ParsedDocument finalOcrReady = ocrReady;
            ParsedDocument normalized = runStage(job, IngestionStageType.NORMALIZATION,
                    () -> normalizationService.normalize(finalOcrReady));
            persistArtifact(document, version, normalized, "NORMALIZED_DOCUMENT");

            List<ChunkSlice> chunkSlices = runStage(job, IngestionStageType.CHUNKING,
                    () -> chunkingStrategy.chunk(normalized));
            List<List<Float>> embeddings = runStage(job, IngestionStageType.EMBEDDING,
                    () -> embedInBatches(chunkSlices));
            persistEmbeddingManifest(
                    document,
                    version,
                    normalized,
                    chunkSlices.size(),
                    embeddings.isEmpty() ? 0 : embeddings.getFirst().size());
            runStage(job, IngestionStageType.INDEXING, () -> {
                index(version, document, chunkSlices, embeddings, normalized);
                return null;
            });
            runStage(job, IngestionStageType.FINALIZATION, () -> {
                validateIndexedVersion(version, chunkSlices.size());
                activateVersion(context, normalized, chunkSlices.size());
                return null;
            });
            completePipeline(context, chunkSlices.size());
        } catch (Exception ex) {
            failPipeline(context, ex);
        }
    }

    private PipelineContext preparePipeline(UUID jobId) {
        return transactionTemplate.execute(status -> {
            IngestionJobRecord job = jobRepository.findById(jobId)
                    .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));
            if (job.getStatus() != IngestionJobStatus.RUNNING) {
                return null;
            }
            DocumentRecord document = documentRepository.findById(job.getDocumentId())
                    .orElseThrow(() -> new IllegalArgumentException("Document not found: " + job.getDocumentId()));
            DocumentVersionRecord version = versionRepository.findById(job.getDocumentVersionId())
                    .orElseThrow(() -> new IllegalArgumentException("Document version not found: " + job.getDocumentVersionId()));
            boolean servingVersionExists = servingVersion(document, version) != null;
            List<String> artifactPaths = extractionArtifactRepository
                    .findByDocumentVersionIdOrderByCreatedAtAsc(version.getId()).stream()
                    .map(ExtractionArtifactRecord::getArtifactPath)
                    .toList();

            document.setStatus(servingVersionExists ? DocumentLifecycleStatus.READY : DocumentLifecycleStatus.PROCESSING);
            version.setStatus(DocumentVersionStatus.PROCESSING);
            resetVersionDatabaseState(version.getId());
            return new PipelineContext(job, document, version, servingVersionExists, artifactPaths);
        });
    }

    private void cleanupStaleExternalState(PipelineContext context) {
        for (String artifactPath : context.artifactPaths()) {
            documentStorage.deleteArtifact(artifactPath);
        }
        vectorIndex.deleteDocumentVersion(context.version().getIndexAlias(), context.version().getId());
    }

    private void activateVersion(PipelineContext context, ParsedDocument normalized, int chunkCount) {
        transactionTemplate.executeWithoutResult(status -> {
            assertLeaseEpoch(context.job());
            DocumentRecord document = documentRepository.findById(context.document().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Document not found: " + context.document().getId()));
            DocumentVersionRecord version = versionRepository.findById(context.version().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Document version not found: " + context.version().getId()));
            markPreviousVersionsSuperseded(document, version);
            version.setStatus(DocumentVersionStatus.READY);
            version.setParserVersion(normalized.getMetadata().getOrDefault("parserId", "unknown").toString());
            version.setLanguageCode(normalized.getLanguageCode());
            version.setPageCount(normalized.getPageCount());
            version.setTotalChunks(chunkCount);
            version.setActivatedAt(OffsetDateTime.now());
            document.setActiveVersion(version.getVersionNumber());
            document.setActiveVersionId(version.getId());
            document.setStatus(DocumentLifecycleStatus.READY);
            document.setProcessedAt(OffsetDateTime.now());
        });
    }

    private void completePipeline(PipelineContext context, int chunkCount) {
        transactionTemplate.executeWithoutResult(status -> {
            IngestionJobRecord job = assertLeaseEpoch(context.job());
            job.setStatus(IngestionJobStatus.COMPLETED);
            job.setProgressPercent(100);
            job.setCompletedAt(OffsetDateTime.now());
            job.setNextAttemptAt(null);
            releaseLease(job);
            auditEventService.record(
                    "INGESTION_COMPLETED",
                    context.document().getTenantId(),
                    context.document().getId(),
                    context.version().getId(),
                    Map.of(
                            "jobId", job.getId(),
                            "chunkCount", chunkCount,
                            "indexAlias", context.version().getIndexAlias()));
        });
        metricsRecorder.recordIngestionJob(
                context.job().getJobType(), IngestionJobStatus.COMPLETED.name(), context.job().getAttemptCount());
    }

    private void failPipeline(PipelineContext context, Exception failure) {
        if (!ingestionLeaseService.isActive(context.job())) {
            return;
        }
        String failureMessage = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        transactionTemplate.executeWithoutResult(status -> {
            IngestionJobRecord job = assertLeaseEpoch(context.job());
            DocumentRecord document = documentRepository.findById(context.document().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Document not found: " + context.document().getId()));
            DocumentVersionRecord version = versionRepository.findById(context.version().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Document version not found: " + context.version().getId()));
            job.setFailureReason(failureMessage);
            if (job.getAttemptCount() < properties.getIngestion().getMaxRetries()) {
                job.setStatus(IngestionJobStatus.RETRYING);
                job.setProgressPercent(0);
                job.setNextAttemptAt(OffsetDateTime.now().plusSeconds(backoffSeconds(job.getAttemptCount())));
                releaseLease(job);
                version.setStatus(DocumentVersionStatus.PENDING);
                document.setStatus(context.servingVersionExists()
                        ? DocumentLifecycleStatus.READY
                        : DocumentLifecycleStatus.PROCESSING);
                auditEventService.record(
                        "INGESTION_RETRY_SCHEDULED",
                        document.getTenantId(),
                        document.getId(),
                        version.getId(),
                        Map.of(
                                "jobId", job.getId(),
                                "attemptCount", job.getAttemptCount(),
                                "nextAttemptAt", job.getNextAttemptAt(),
                                "error", failureMessage));
                return;
            }
            job.setStatus(IngestionJobStatus.FAILED);
            job.setCompletedAt(OffsetDateTime.now());
            job.setNextAttemptAt(null);
            releaseLease(job);
            version.setStatus(DocumentVersionStatus.FAILED);
            document.setStatus(context.servingVersionExists()
                    ? DocumentLifecycleStatus.READY
                    : DocumentLifecycleStatus.FAILED);
            auditEventService.record(
                    "INGESTION_FAILED",
                    document.getTenantId(),
                    document.getId(),
                    version.getId(),
                    Map.of("jobId", job.getId(), "error", failureMessage, "attemptCount", job.getAttemptCount()));
        });
        IngestionJobStatus outcome = context.job().getAttemptCount() < properties.getIngestion().getMaxRetries()
                ? IngestionJobStatus.RETRYING
                : IngestionJobStatus.FAILED;
        metricsRecorder.recordIngestionJob(context.job().getJobType(), outcome.name(), context.job().getAttemptCount());
    }

    private IngestionJobRecord assertLeaseEpoch(IngestionJobRecord expected) {
        IngestionJobRecord current = jobRepository.findById(expected.getId())
                .orElseThrow(() -> new IllegalArgumentException("Job not found: " + expected.getId()));
        if (current.getStatus() != IngestionJobStatus.RUNNING
                || current.getExecutionEpoch() == null
                || !current.getExecutionEpoch().equals(expected.getExecutionEpoch())
                || current.getLeaseOwner() == null
                || !current.getLeaseOwner().equals(expected.getLeaseOwner())) {
            throw new LeaseLostException(expected.getId());
        }
        return current;
    }

    private void releaseLease(IngestionJobRecord job) {
        job.setLeaseOwner(null);
        job.setLeaseExpiresAt(null);
        job.setHeartbeatAt(null);
    }

    private void markPreviousVersionsSuperseded(DocumentRecord document, DocumentVersionRecord activatedVersion) {
        UUID previousActiveVersionId = document.getActiveVersionId();
        if (previousActiveVersionId == null || previousActiveVersionId.equals(activatedVersion.getId())) {
            return;
        }
        versionRepository.findById(previousActiveVersionId)
                .filter(previous -> previous.getDocumentId().equals(document.getId()))
                .ifPresent(previous -> previous.setStatus(DocumentVersionStatus.SUPERSEDED));
    }

    private DocumentVersionRecord servingVersion(DocumentRecord document, DocumentVersionRecord buildingVersion) {
        UUID activeVersionId = document.getActiveVersionId();
        if (activeVersionId == null || activeVersionId.equals(buildingVersion.getId())) {
            return null;
        }
        return versionRepository.findById(activeVersionId)
                .filter(version -> version.getDocumentId().equals(document.getId()))
                .filter(version -> version.getStatus() == DocumentVersionStatus.READY)
                .orElse(null);
    }

    private void persistArtifact(DocumentRecord document, DocumentVersionRecord version, ParsedDocument parsed) throws Exception {
        persistArtifact(document, version, parsed, "PARSED_DOCUMENT");
    }

    private void persistArtifact(
            DocumentRecord document,
            DocumentVersionRecord version,
            ParsedDocument parsed,
            String artifactType) throws Exception {
        Path stagingFile = Files.createTempFile("rag-artifact-", ".json");
        String artifactPath;
        try {
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(stagingFile.toFile(), parsed);
            artifactPath = documentStorage.storeArtifact(
                    document.getTenantId(),
                    document.getId(),
                    version.getId(),
                    artifactType,
                    stagingFile);
        } finally {
            Files.deleteIfExists(stagingFile);
        }
        ExtractionArtifactRecord artifact = ExtractionArtifactRecord.builder()
                .documentId(document.getId())
                .documentVersionId(version.getId())
                .artifactType(artifactType)
                .artifactPath(artifactPath)
                .metadataJson(writeJson(artifactMetadata(document, version, parsed, artifactType)))
                .createdAt(OffsetDateTime.now())
                .build();
        transactionTemplate.executeWithoutResult(status -> extractionArtifactRepository.save(artifact));
    }

    private void persistEmbeddingManifest(
            DocumentRecord document,
            DocumentVersionRecord version,
            ParsedDocument parsed,
            int chunkCount,
            int dimensions) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("tenantId", document.getTenantId());
        metadata.put("sourceMetadata", mergedDocumentMetadata(document, version));
        metadata.put("activeParserVersion", parsed.getMetadata().getOrDefault("parserId", version.getParserVersion()));
        metadata.put("languageCode", parsed.getLanguageCode());
        metadata.put("ocrMetadata", ocrMetadata(parsed));
        EmbeddingManifestRecord manifest = EmbeddingManifestRecord.builder()
                .documentId(document.getId())
                .documentVersionId(version.getId())
                .embeddingProvider(embeddingProviderRegistry.defaultProvider().providerId())
                .embeddingModel(embeddingProviderRegistry.defaultProvider().modelId())
                .dimensions(dimensions)
                .chunkCount(chunkCount)
                .indexAlias(version.getIndexAlias())
                .metadataJson(writeJson(metadata))
                .createdAt(OffsetDateTime.now())
                .build();
        transactionTemplate.executeWithoutResult(status -> embeddingManifestRepository.save(manifest));
    }

    private void index(
            DocumentVersionRecord version,
            DocumentRecord document,
            List<ChunkSlice> slices,
            List<List<Float>> embeddings,
            ParsedDocument parsed) {

        String alias = version.getIndexAlias() == null || version.getIndexAlias().isBlank()
                ? properties.getQdrant().getCollectionName()
                : version.getIndexAlias();
        vectorIndex.ensureCollection(alias, embeddings.isEmpty() ? 768 : embeddings.getFirst().size());
        Map<String, Object> documentMetadata = mergedDocumentMetadata(document, version);
        Map<String, Object> ocrMetadata = ocrMetadata(parsed);
        List<String> aclTags = aclTags(document.getTenantId(), document.getAccessTagsJson());
        boolean aclRestricted = !aclTags.isEmpty();

        int batchSize = Math.max(1, properties.getIngestion().getBatchSize());
        for (int start = 0; start < slices.size(); start += batchSize) {
            int end = Math.min(slices.size(), start + batchSize);
            List<ChunkRecord> chunkRecords = new ArrayList<>(end - start);
            List<ChunkMetadataRecord> metadataRecords = new ArrayList<>(end - start);
            List<VectorIndex.VectorIndexRecord> vectorRecords = new ArrayList<>(end - start);
            for (int index = start; index < end; index++) {
                ChunkSlice slice = slices.get(index);
                UUID chunkId = deterministicChunkId(version.getId(), index);
                chunkRecords.add(ChunkRecord.builder()
                        .chunkId(chunkId)
                        .documentId(document.getId())
                        .documentVersionId(version.getId())
                        .chunkOrdinal(index)
                        .content(slice.getContent())
                        .build());

                Map<String, Object> metadata = new LinkedHashMap<>();
                metadata.put("parserLanguage", parsed.getLanguageCode());
                metadata.put("tenantId", document.getTenantId());
                metadata.put("accessTagsJson", document.getAccessTagsJson());
                metadata.put("parserVersion", parsed.getMetadata().getOrDefault("parserId", version.getParserVersion()));
                metadata.put("versionNumber", version.getVersionNumber());
                metadata.put("sourceMetadata", documentMetadata);
                metadata.put("ocrMetadata", ocrMetadata);
                metadata.put("sourceUri", stringValue(documentMetadata.get("sourceUri")));
                metadata.put("author", stringValue(documentMetadata.get("author")));
                metadata.put("ocrApplied", booleanValue(ocrMetadata.get("ocrApplied")));
                metadata.put("ocrProvider", stringValue(ocrMetadata.get("ocrProvider")));
                metadata.put("aclTags", aclTags);
                metadata.put("aclRestricted", aclRestricted);
                metadataRecords.add(ChunkMetadataRecord.builder()
                        .documentId(document.getId())
                        .documentVersionId(version.getId())
                        .chunkId(chunkId)
                        .chunkIndex(index)
                        .pageNumber(slice.getPageNumber())
                        .sectionTitle(slice.getSectionTitle())
                        .subsectionTitle(slice.getSubsectionTitle())
                        .sectionPath(slice.getSectionPath())
                        .contentKind(slice.getContentKind())
                        .tokenCount(slice.getTokenCount())
                        .documentHash(document.getSha256Hash())
                        .embeddingModel(embeddingProviderRegistry.defaultProvider().modelId())
                        .indexAlias(alias)
                        .metadataJson(writeJson(metadata))
                        .build());

                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("tenantId", document.getTenantId());
                payload.put("documentId", document.getId().toString());
                payload.put("documentVersionId", version.getId().toString());
                payload.put("versionNumber", version.getVersionNumber());
                payload.put("chunkId", chunkId.toString());
                payload.put("chunkIndex", index);
                payload.put("section", slice.getSectionTitle());
                payload.put("subsection", slice.getSubsectionTitle());
                payload.put("page", slice.getPageNumber());
                payload.put("fileName", document.getFileName());
                payload.put("documentTitle", document.getFileName());
                payload.put("contentKind", slice.getContentKind());
                payload.put("sectionPath", slice.getSectionPath());
                payload.put("documentHash", document.getSha256Hash());
                payload.put("embeddingModel", embeddingProviderRegistry.defaultProvider().modelId());
                payload.put("languageCode", parsed.getLanguageCode());
                payload.put("aclTags", aclTags);
                payload.put("aclRestricted", aclRestricted);
                vectorRecords.add(new VectorIndex.VectorIndexRecord(
                        chunkId.toString(), embeddings.get(index), payload));
            }
            transactionTemplate.executeWithoutResult(status -> {
                chunkRecords.forEach(chunkRepository::save);
                metadataRecords.forEach(chunkMetadataRepository::save);
            });
            vectorIndex.upsert(alias, vectorRecords);
        }
    }

    private List<List<Float>> embedInBatches(List<ChunkSlice> slices) {
        int batchSize = Math.max(1, properties.getIngestion().getBatchSize());
        List<List<Float>> embeddings = new ArrayList<>(slices.size());
        for (int start = 0; start < slices.size(); start += batchSize) {
            int end = Math.min(slices.size(), start + batchSize);
            List<String> texts = slices.subList(start, end).stream().map(ChunkSlice::getContent).toList();
            List<List<Float>> batch = embeddingProviderRegistry.defaultProvider().embedBatch(texts);
            if (batch.size() != texts.size()) {
                throw new IllegalStateException(
                        "Embedding provider returned " + batch.size() + " vectors for batch size " + texts.size());
            }
            embeddings.addAll(batch);
        }
        return embeddings;
    }

    private Map<String, Object> artifactMetadata(
            DocumentRecord document,
            DocumentVersionRecord version,
            ParsedDocument parsed,
            String artifactType) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("artifactType", artifactType);
        metadata.put("parserId", parsed.getMetadata().getOrDefault("parserId", "unknown"));
        metadata.put("languageCode", parsed.getLanguageCode());
        metadata.put("pageCount", parsed.getPageCount());
        metadata.put("sourceMetadata", mergedDocumentMetadata(document, version));
        metadata.put("ocrMetadata", ocrMetadata(parsed));
        if (parsed.getMetadata() != null) {
            metadata.put("parsedDocumentMetadata", parsed.getMetadata());
        }
        return metadata;
    }

    private Map<String, Object> mergedDocumentMetadata(DocumentRecord document, DocumentVersionRecord version) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.putAll(readJsonMap(document.getSourceMetadataJson()));
        metadata.putAll(readJsonMap(version.getMetadataJson()));
        return metadata;
    }

    private Map<String, Object> ocrMetadata(ParsedDocument parsed) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (parsed.getMetadata() != null) {
            copyIfPresent(parsed.getMetadata(), metadata, "ocrApplied");
            copyIfPresent(parsed.getMetadata(), metadata, "ocrProvider");
            copyIfPresent(parsed.getMetadata(), metadata, "ocrLanguage");
            copyIfPresent(parsed.getMetadata(), metadata, "ocrPageCount");
            copyIfPresent(parsed.getMetadata(), metadata, "ocrNonBlankPageCount");
            copyIfPresent(parsed.getMetadata(), metadata, "ocrDurationHint");
            copyIfPresent(parsed.getMetadata(), metadata, "ocrSourceKind");
        }

        double confidenceSum = 0.0d;
        int confidenceCount = 0;
        if (parsed.getSections() != null) {
            for (var section : parsed.getSections()) {
                if (section.getMetadata() == null) {
                    continue;
                }
                Object confidence = section.getMetadata().get("ocrConfidence");
                if (confidence instanceof Number number && number.doubleValue() >= 0.0d) {
                    confidenceSum += number.doubleValue();
                    confidenceCount++;
                }
            }
        }
        if (confidenceCount > 0) {
            metadata.put("ocrConfidenceSummary", confidenceSum / confidenceCount);
            metadata.put("ocrConfidenceCount", confidenceCount);
        }
        return metadata;
    }

    private Map<String, Object> readJsonMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> value = objectMapper.readValue(json, Map.class);
            return value == null ? Map.of() : value;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize metadata json", ex);
        }
    }

    private void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source.containsKey(key) && source.get(key) != null) {
            target.put(key, source.get(key));
        }
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value != null && Boolean.parseBoolean(value.toString());
    }

    private void validateIndexedVersion(DocumentVersionRecord version, int expectedChunkCount) {
        long indexedChunkCount = vectorIndex.countDocumentVersion(version.getIndexAlias(), version.getId());
        if (indexedChunkCount != expectedChunkCount) {
            throw new IllegalStateException(
                    "Indexed chunk count mismatch for version %s: expected %d but found %d"
                            .formatted(version.getId(), expectedChunkCount, indexedChunkCount));
        }
    }

    private void resetVersionDatabaseState(UUID documentVersionId) {
        extractionArtifactRepository.deleteByDocumentVersionId(documentVersionId);
        embeddingManifestRepository.deleteByDocumentVersionId(documentVersionId);
        chunkMetadataRepository.deleteByDocumentVersionId(documentVersionId);
        chunkRepository.deleteByDocumentVersionId(documentVersionId);
    }

    private <T> T runStage(IngestionJobRecord job, IngestionStageType stage, StageAction<T> action) throws Exception {
        LeaseHeartbeat heartbeat = startHeartbeat(job);
        OffsetDateTime startedAt = OffsetDateTime.now();
        IngestionStageRunRecord stageRun = transactionTemplate.execute(status -> stageRepository.save(IngestionStageRunRecord.builder()
                .ingestionJobId(job.getId())
                .stage(stage)
                .status(IngestionJobStatus.RUNNING)
                .message(stage.name() + " started")
                .startedAt(startedAt)
                .build()));
        if (stageRun == null) {
            throw new IllegalStateException("Failed to persist stage checkpoint " + stage);
        }
        try {
            T value = action.run();
            heartbeat.close();
            if (heartbeat.lost() || !ingestionLeaseService.renew(job, progressFor(stage))) {
                throw new LeaseLostException(job.getId());
            }
            stageRun.setStatus(IngestionJobStatus.COMPLETED);
            stageRun.setCompletedAt(OffsetDateTime.now());
            stageRun.setDurationMs(java.time.Duration.between(startedAt, stageRun.getCompletedAt()).toMillis());
            stageRun.setMessage(stage.name() + " completed");
            transactionTemplate.executeWithoutResult(status -> stageRepository.save(stageRun));
            metricsRecorder.recordIngestionStage(stage.name(), stageRun.getStatus().name(), java.time.Duration.ofMillis(stageRun.getDurationMs()));
            return value;
        } catch (Exception ex) {
            heartbeat.close();
            stageRun.setStatus(IngestionJobStatus.FAILED);
            stageRun.setCompletedAt(OffsetDateTime.now());
            stageRun.setDurationMs(java.time.Duration.between(startedAt, stageRun.getCompletedAt()).toMillis());
            stageRun.setMessage(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
            transactionTemplate.executeWithoutResult(status -> stageRepository.save(stageRun));
            metricsRecorder.recordIngestionStage(stage.name(), stageRun.getStatus().name(), java.time.Duration.ofMillis(stageRun.getDurationMs()));
            throw ex;
        }
    }

    private LeaseHeartbeat startHeartbeat(IngestionJobRecord job) {
        if (!ingestionLeaseService.renew(job, null)) {
            throw new LeaseLostException(job.getId());
        }
        AtomicBoolean lost = new AtomicBoolean(false);
        long periodSeconds = Math.max(1, properties.getIngestion().getLeaseDurationSeconds() / 3L);
        ScheduledFuture<?> future = leaseHeartbeatExecutor.scheduleWithFixedDelay(
                () -> {
                    try {
                        if (!ingestionLeaseService.renew(job, null)) {
                            lost.set(true);
                        }
                    } catch (RuntimeException ex) {
                        lost.set(true);
                    }
                },
                periodSeconds,
                periodSeconds,
                TimeUnit.SECONDS);
        return new LeaseHeartbeat(future, lost);
    }

    @PreDestroy
    void closeLeaseHeartbeatExecutor() {
        leaseHeartbeatExecutor.shutdownNow();
    }

    private int progressFor(IngestionStageType stage) {
        return switch (stage) {
            case PARSING -> 20;
            case OCR -> 30;
            case NORMALIZATION -> 40;
            case CHUNKING -> 60;
            case EMBEDDING -> 80;
            case INDEXING -> 95;
            case FINALIZATION -> 100;
            default -> 10;
        };
    }

    private UUID deterministicChunkId(UUID versionId, int ordinal) {
        return UUID.nameUUIDFromBytes((versionId + ":" + ordinal).getBytes(StandardCharsets.UTF_8));
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize json", ex);
        }
    }

    private long backoffSeconds(int attemptCount) {
        return Math.min(300L, (long) Math.pow(2, Math.max(1, attemptCount)));
    }

    private List<String> readAccessTags(String accessTagsJson) {
        if (accessTagsJson == null || accessTagsJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(accessTagsJson, objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize access tags", ex);
        }
    }

    private List<String> aclTags(String tenantId, String accessTagsJson) {
        return readAccessTags(accessTagsJson).stream()
                .filter(tag -> tag != null && !tag.isBlank())
                .map(String::trim)
                .filter(tag -> !tag.equals(tenantId))
                .distinct()
                .toList();
    }

    @FunctionalInterface
    private interface StageAction<T> {
        T run() throws Exception;
    }

    private record PipelineContext(
            IngestionJobRecord job,
            DocumentRecord document,
            DocumentVersionRecord version,
            boolean servingVersionExists,
            List<String> artifactPaths) {
    }

    private record LeaseHeartbeat(ScheduledFuture<?> future, AtomicBoolean lostFlag) implements AutoCloseable {
        boolean lost() {
            return lostFlag.get();
        }

        @Override
        public void close() {
            future.cancel(false);
        }
    }

    private static final class LeaseLostException extends IllegalStateException {
        private LeaseLostException(UUID jobId) {
            super("Ingestion lease lost for job " + jobId);
        }
    }
}
