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
import lombok.RequiredArgsConstructor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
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

    public void submit(UUID jobId) {
        if (properties.getIngestion().isAsyncEnabled()) {
            taskExecutor.execute(() -> process(jobId));
        } else {
            process(jobId);
        }
    }

    public void process(UUID jobId) {
        transactionTemplate.executeWithoutResult(status -> {
            OffsetDateTime now = OffsetDateTime.now();
            int claimed = jobRepository.claimJob(
                    jobId,
                    IngestionJobStatus.RUNNING,
                    List.of(IngestionJobStatus.QUEUED, IngestionJobStatus.RETRYING),
                    now,
                    now);
            if (claimed == 0) {
                return;
            }

            IngestionJobRecord job = jobRepository.findById(jobId)
                    .orElseThrow(() -> new IllegalArgumentException("Job not found: " + jobId));
            DocumentRecord document = documentRepository.findById(job.getDocumentId())
                    .orElseThrow(() -> new IllegalArgumentException("Document not found: " + job.getDocumentId()));
            DocumentVersionRecord version = versionRepository.findById(job.getDocumentVersionId())
                    .orElseThrow(() -> new IllegalArgumentException("Document version not found: " + job.getDocumentVersionId()));
            DocumentVersionRecord servingVersion = servingVersion(document, version);

            document.setStatus(servingVersion == null ? DocumentLifecycleStatus.PROCESSING : DocumentLifecycleStatus.READY);
            version.setStatus(DocumentVersionStatus.PROCESSING);
            resetVersionState(version);

            try {
                Path path = documentStorage.resolve(document.getStoragePath());
                ParsedDocument parsed = runStage(job, IngestionStageType.PARSING, () -> parserRouter.parse(path, document.getFileName(), document.getMimeType()));
                persistArtifact(document, version, parsed);
                ParsedDocument ocrReady = parsed;
                if (parserRouter.shouldRunOcr(parsed)) {
                    ocrReady = runStage(job, IngestionStageType.OCR, () -> parserRouter.runOcr(path, document.getFileName(), document.getMimeType(), parsed));
                    persistArtifact(document, version, ocrReady, "OCR_DOCUMENT", "ocr.json");
                }
                ParsedDocument finalOcrReady = ocrReady;
                ParsedDocument normalized = runStage(job, IngestionStageType.NORMALIZATION, () -> normalizationService.normalize(finalOcrReady));
                persistArtifact(document, version, normalized, "NORMALIZED_DOCUMENT", "normalized.json");

                List<ChunkSlice> chunkSlices = runStage(job, IngestionStageType.CHUNKING, () -> chunkingStrategy.chunk(normalized));
                List<List<Float>> embeddings = runStage(job, IngestionStageType.EMBEDDING, () ->
                        embeddingProviderRegistry.defaultProvider().embedBatch(chunkSlices.stream().map(ChunkSlice::getContent).toList()));
                persistEmbeddingManifest(document, version, normalized, chunkSlices.size(), embeddings.isEmpty() ? 0 : embeddings.getFirst().size());
                runStage(job, IngestionStageType.INDEXING, () -> {
                    index(version, document, chunkSlices, embeddings, normalized);
                    return null;
                });
                runStage(job, IngestionStageType.FINALIZATION, () -> {
                    validateIndexedVersion(version, chunkSlices.size());
                    markPreviousVersionsSuperseded(document, version);
                    version.setStatus(DocumentVersionStatus.READY);
                    version.setParserVersion(normalized.getMetadata().getOrDefault("parserId", "unknown").toString());
                    version.setLanguageCode(normalized.getLanguageCode());
                    version.setPageCount(normalized.getPageCount());
                    version.setTotalChunks(chunkSlices.size());
                    version.setActivatedAt(OffsetDateTime.now());

                    document.setActiveVersion(version.getVersionNumber());
                    document.setActiveVersionId(version.getId());
                    document.setStatus(DocumentLifecycleStatus.READY);
                    document.setProcessedAt(OffsetDateTime.now());
                    return null;
                });

                job.setStatus(IngestionJobStatus.COMPLETED);
                job.setProgressPercent(100);
                job.setCompletedAt(OffsetDateTime.now());
                job.setNextAttemptAt(null);
                metricsRecorder.recordIngestionJob(job.getJobType(), job.getStatus().name(), job.getAttemptCount());
                auditEventService.record(
                        "INGESTION_COMPLETED",
                        document.getTenantId(),
                        document.getId(),
                        version.getId(),
                        Map.of("jobId", jobId, "chunkCount", chunkSlices.size(), "indexAlias", version.getIndexAlias()));
            } catch (Exception ex) {
                job.setFailureReason(ex.getMessage());
                if (job.getAttemptCount() < properties.getIngestion().getMaxRetries()) {
                    job.setStatus(IngestionJobStatus.RETRYING);
                    job.setProgressPercent(0);
                    job.setNextAttemptAt(OffsetDateTime.now().plusSeconds(backoffSeconds(job.getAttemptCount())));
                    version.setStatus(DocumentVersionStatus.PENDING);
                    document.setStatus(servingVersion == null ? DocumentLifecycleStatus.PROCESSING : DocumentLifecycleStatus.READY);
                    metricsRecorder.recordIngestionJob(job.getJobType(), job.getStatus().name(), job.getAttemptCount());
                    auditEventService.record(
                            "INGESTION_RETRY_SCHEDULED",
                            document.getTenantId(),
                            document.getId(),
                            version.getId(),
                            Map.of(
                                    "jobId", jobId,
                                    "attemptCount", job.getAttemptCount(),
                                    "nextAttemptAt", job.getNextAttemptAt(),
                                    "error", ex.getMessage()));
                    return;
                }

                job.setStatus(IngestionJobStatus.FAILED);
                job.setCompletedAt(OffsetDateTime.now());
                job.setNextAttemptAt(null);
                version.setStatus(DocumentVersionStatus.FAILED);
                document.setStatus(servingVersion == null ? DocumentLifecycleStatus.FAILED : DocumentLifecycleStatus.READY);
                metricsRecorder.recordIngestionJob(job.getJobType(), job.getStatus().name(), job.getAttemptCount());
                auditEventService.record(
                        "INGESTION_FAILED",
                        document.getTenantId(),
                        document.getId(),
                        version.getId(),
                        Map.of("jobId", jobId, "error", ex.getMessage(), "attemptCount", job.getAttemptCount()));
            }
        });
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
        persistArtifact(document, version, parsed, "PARSED_DOCUMENT", "parsed.json");
    }

    private void persistArtifact(
            DocumentRecord document,
            DocumentVersionRecord version,
            ParsedDocument parsed,
            String artifactType,
            String artifactSuffix) throws Exception {
        Path artifactPath = Path.of(properties.getStorage().getArtifactPath())
                .toAbsolutePath()
                .normalize()
                .resolve(document.getId() + "_" + version.getVersionNumber() + "_" + artifactSuffix);
        Files.createDirectories(artifactPath.getParent());
        Files.writeString(artifactPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(parsed), StandardCharsets.UTF_8);
        extractionArtifactRepository.save(ExtractionArtifactRecord.builder()
                .documentId(document.getId())
                .documentVersionId(version.getId())
                .artifactType(artifactType)
                .artifactPath(artifactPath.toString())
                .metadataJson(writeJson(artifactMetadata(document, version, parsed, artifactType)))
                .createdAt(OffsetDateTime.now())
                .build());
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
        embeddingManifestRepository.save(EmbeddingManifestRecord.builder()
                .documentId(document.getId())
                .documentVersionId(version.getId())
                .embeddingProvider(embeddingProviderRegistry.defaultProvider().providerId())
                .embeddingModel(embeddingProviderRegistry.defaultProvider().modelId())
                .dimensions(dimensions)
                .chunkCount(chunkCount)
                .indexAlias(version.getIndexAlias())
                .metadataJson(writeJson(metadata))
                .createdAt(OffsetDateTime.now())
                .build());
    }

    private void index(
            DocumentVersionRecord version,
            DocumentRecord document,
            List<ChunkSlice> slices,
            List<List<Float>> embeddings,
            ParsedDocument parsed) {

        String alias = version.getIndexAlias() == null || version.getIndexAlias().isBlank()
                ? "rag_chunks"
                : version.getIndexAlias();
        vectorIndex.ensureCollection(alias, embeddings.isEmpty() ? 768 : embeddings.getFirst().size());
        Map<String, Object> documentMetadata = mergedDocumentMetadata(document, version);
        Map<String, Object> ocrMetadata = ocrMetadata(parsed);
        List<String> aclTags = aclTags(document.getTenantId(), document.getAccessTagsJson());
        boolean aclRestricted = !aclTags.isEmpty();

        List<VectorIndex.VectorIndexRecord> records = new ArrayList<>();
        for (int index = 0; index < slices.size(); index++) {
            ChunkSlice slice = slices.get(index);
            UUID chunkId = deterministicChunkId(version.getId(), index);

            chunkRepository.save(ChunkRecord.builder()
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

            chunkMetadataRepository.save(ChunkMetadataRecord.builder()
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
            payload.put("parserVersion", parsed.getMetadata().getOrDefault("parserId", version.getParserVersion()));
            payload.put("indexAlias", alias);
            payload.put("accessTags", readAccessTags(document.getAccessTagsJson()));
            payload.put("aclTags", aclTags);
            payload.put("aclRestricted", aclRestricted);
            payload.put("sourceUri", stringValue(documentMetadata.get("sourceUri")));
            payload.put("author", stringValue(documentMetadata.get("author")));
            payload.put("languageCode", parsed.getLanguageCode());
            payload.put("ocrApplied", booleanValue(ocrMetadata.get("ocrApplied")));
            payload.put("ocrProvider", stringValue(ocrMetadata.get("ocrProvider")));
            payload.put("ocrSourceKind", stringValue(ocrMetadata.get("ocrSourceKind")));
            payload.put("ocrConfidenceSummary", ocrMetadata.get("ocrConfidenceSummary"));
            payload.put("content", slice.getContent());

            records.add(new VectorIndex.VectorIndexRecord(chunkId.toString(), embeddings.get(index), payload));
        }

        vectorIndex.upsert(alias, records);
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

    private void resetVersionState(DocumentVersionRecord version) {
        deleteArtifactFiles(version.getId());
        extractionArtifactRepository.deleteByDocumentVersionId(version.getId());
        embeddingManifestRepository.deleteByDocumentVersionId(version.getId());
        chunkMetadataRepository.deleteByDocumentVersionId(version.getId());
        chunkRepository.deleteByDocumentVersionId(version.getId());
        vectorIndex.deleteDocumentVersion(version.getIndexAlias(), version.getId());
    }

    private void deleteArtifactFiles(UUID documentVersionId) {
        List<ExtractionArtifactRecord> artifacts = extractionArtifactRepository.findByDocumentVersionIdOrderByCreatedAtAsc(documentVersionId);
        for (ExtractionArtifactRecord artifact : artifacts) {
            try {
                Files.deleteIfExists(Path.of(artifact.getArtifactPath()));
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to delete stale artifact " + artifact.getArtifactPath(), ex);
            }
        }
    }

    private <T> T runStage(IngestionJobRecord job, IngestionStageType stage, StageAction<T> action) throws Exception {
        OffsetDateTime startedAt = OffsetDateTime.now();
        IngestionStageRunRecord stageRun = stageRepository.save(IngestionStageRunRecord.builder()
                .ingestionJobId(job.getId())
                .stage(stage)
                .status(IngestionJobStatus.RUNNING)
                .message(stage.name() + " started")
                .startedAt(startedAt)
                .build());
        try {
            T value = action.run();
            stageRun.setStatus(IngestionJobStatus.COMPLETED);
            stageRun.setCompletedAt(OffsetDateTime.now());
            stageRun.setDurationMs(java.time.Duration.between(startedAt, stageRun.getCompletedAt()).toMillis());
            stageRun.setMessage(stage.name() + " completed");
            metricsRecorder.recordIngestionStage(stage.name(), stageRun.getStatus().name(), java.time.Duration.ofMillis(stageRun.getDurationMs()));
            job.setProgressPercent(progressFor(stage));
            return value;
        } catch (Exception ex) {
            stageRun.setStatus(IngestionJobStatus.FAILED);
            stageRun.setCompletedAt(OffsetDateTime.now());
            stageRun.setDurationMs(java.time.Duration.between(startedAt, stageRun.getCompletedAt()).toMillis());
            stageRun.setMessage(ex.getMessage());
            metricsRecorder.recordIngestionStage(stage.name(), stageRun.getStatus().name(), java.time.Duration.ofMillis(stageRun.getDurationMs()));
            throw ex;
        }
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
}
