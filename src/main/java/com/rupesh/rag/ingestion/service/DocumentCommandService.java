package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.common.exception.ResourceNotFoundException;
import com.rupesh.rag.common.exception.ResourceConflictException;
import com.rupesh.rag.common.exception.QuotaExceededException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.api.document.dto.DocumentAcceptedResponse;
import com.rupesh.rag.common.util.HashUtil;
import com.rupesh.rag.indexing.service.EmbeddingProviderRegistry;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.repository.TenantUsageRecordRepository;
import com.rupesh.rag.storage.spi.DocumentStorage;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentCommandService {

    private final DocumentRecordRepository documentRepository;
    private final DocumentVersionRecordRepository versionRepository;
    private final IngestionJobRecordRepository jobRepository;
    private final DocumentStorage documentStorage;
    private final IngestionPipelineOrchestrator ingestionPipelineOrchestrator;
    private final EmbeddingProviderRegistry embeddingProviderRegistry;
    private final TenantResolutionService tenantResolutionService;
    private final EnterpriseRagProperties properties;
    private final ObjectMapper objectMapper;
    private final AuditEventService auditEventService;
    private final TenantUsageRecordRepository tenantUsageRepository;
    private final TransactionTemplate transactionTemplate;

    public DocumentAcceptedResponse upload(
            MultipartFile file,
            String tenantId,
            String sourceUri,
            String accessTags,
            String metadataJson) throws IOException {
        String resolvedTenant = tenantResolutionService.resolve(tenantId);
        String sha256Hash = HashUtil.generateSha256(file);
        DocumentRecord existing = documentRepository.findByTenantIdAndSha256Hash(resolvedTenant, sha256Hash).orElse(null);
        if (existing != null) {
            DocumentVersionRecord existingVersion = existing.getActiveVersionId() == null
                    ? null
                    : versionRepository.findById(existing.getActiveVersionId()).orElse(null);
            IngestionJobRecord latestJob = jobRepository.findFirstByDocumentIdOrderByCreatedAtDesc(existing.getId()).orElse(null);
            if (existing.getStatus() == DocumentLifecycleStatus.FAILED) {
                if (isInFlight(latestJob)) {
                    return accepted(existing, existingVersion, latestJob);
                }
                return reindex(existing.getId(), resolvedTenant);
            }
            if (isInFlight(latestJob)) {
                return accepted(existing, existingVersion, latestJob);
            }
            return accepted(existing, existingVersion, null);
        }

        List<String> resolvedAccessTags = parseAccessTags(resolvedTenant, accessTags);
        Map<String, Object> sourceMetadata = parseMetadata(sourceUri, metadataJson);
        reserveTenantCapacity(resolvedTenant, file.getSize(), resolvedAccessTags.size());
        DocumentStorage.StoredDocument storedDocument;
        try {
            storedDocument = documentStorage.store(resolvedTenant, file);
        } catch (IOException ex) {
            releaseReservationAfterFailure(resolvedTenant, file.getSize(), ex);
            throw ex;
        } catch (RuntimeException ex) {
            releaseReservationAfterFailure(resolvedTenant, file.getSize(), ex);
            throw ex;
        }

        try {
            DocumentAcceptedResponse response = transactionTemplate.execute(status -> persistUpload(
                    file,
                    resolvedTenant,
                    sourceUri,
                    resolvedAccessTags,
                    sourceMetadata,
                    sha256Hash,
                    storedDocument));
            if (response == null) {
                throw new IllegalStateException("Upload transaction completed without a response");
            }
            return response;
        } catch (RuntimeException ex) {
            try {
                documentStorage.delete(storedDocument.storagePath());
            } catch (RuntimeException cleanupFailure) {
                ex.addSuppressed(cleanupFailure);
                log.error("Failed to remove stored object after upload persistence failure", cleanupFailure);
            }
            releaseReservationAfterFailure(resolvedTenant, file.getSize(), ex);
            throw ex;
        }
    }

    private DocumentAcceptedResponse persistUpload(
            MultipartFile file,
            String resolvedTenant,
            String sourceUri,
            List<String> resolvedAccessTags,
            Map<String, Object> sourceMetadata,
            String sha256Hash,
            DocumentStorage.StoredDocument storedDocument) {
        DocumentRecord document = documentRepository.save(DocumentRecord.builder()
                .tenantId(resolvedTenant)
                .fileName(file.getOriginalFilename())
                .sha256Hash(sha256Hash)
                .storagePath(storedDocument.storagePath())
                .fileSize(storedDocument.sizeBytes())
                .mimeType(file.getContentType())
                .status(DocumentLifecycleStatus.RECEIVED)
                .activeVersion(0)
                .uploadedAt(OffsetDateTime.now())
                .accessTagsJson(writeJson(resolvedAccessTags))
                .sourceMetadataJson(writeJson(sourceMetadata))
                .build());

        DocumentVersionRecord version = versionRepository.save(DocumentVersionRecord.builder()
                .documentId(document.getId())
                .versionNumber(1)
                .status(DocumentVersionStatus.PENDING)
                .parserVersion("pending")
                .embeddingModel(currentEmbeddingModel())
                .indexAlias(indexCollection())
                .createdAt(OffsetDateTime.now())
                .metadataJson(writeJson(sourceMetadata))
                .build());

        document.setActiveVersion(1);
        document.setActiveVersionId(version.getId());
        documentRepository.save(document);

        IngestionJobRecord job = jobRepository.save(IngestionJobRecord.builder()
                .documentId(document.getId())
                .documentVersionId(version.getId())
                .jobType("UPLOAD")
                .status(IngestionJobStatus.QUEUED)
                .attemptCount(0)
                .progressPercent(0)
                .createdAt(OffsetDateTime.now())
                .nextAttemptAt(OffsetDateTime.now())
                .build());

        releaseTenantReservation(resolvedTenant, file.getSize());

        auditEventService.record(
                "DOCUMENT_UPLOADED",
                resolvedTenant,
                document.getId(),
                version.getId(),
                Map.of("jobId", job.getId(), "sourceUri", sourceUri == null ? "" : sourceUri, "accessTags", resolvedAccessTags));
        dispatchAfterCommit(job.getId());
        return accepted(document, version, job);
    }

    @Transactional
    public DocumentAcceptedResponse reindex(UUID documentId, String tenantId) {
        DocumentRecord document = documentRepository.findByIdForUpdate(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + documentId));
        String resolvedTenant = tenantResolutionService.resolve(tenantId);
        if (!document.getTenantId().equals(resolvedTenant)) {
            throw new AccessDeniedException("Requested tenant does not own the target document");
        }
        if (jobRepository.existsByDocumentIdAndStatusIn(
                documentId,
                List.of(IngestionJobStatus.QUEUED, IngestionJobStatus.RUNNING, IngestionJobStatus.RETRYING))) {
            throw new ResourceConflictException("An ingestion or reindex operation is already active for this document");
        }

        int nextVersion = document.getActiveVersion() + 1;
        DocumentVersionRecord version = versionRepository.save(DocumentVersionRecord.builder()
                .documentId(documentId)
                .versionNumber(nextVersion)
                .status(DocumentVersionStatus.PENDING)
                .parserVersion("pending")
                .embeddingModel(currentEmbeddingModel())
                .indexAlias(indexCollection())
                .createdAt(OffsetDateTime.now())
                .metadataJson(writeJson(reindexMetadata(document, resolvedTenant)))
                .build());

        IngestionJobRecord job = jobRepository.save(IngestionJobRecord.builder()
                .documentId(documentId)
                .documentVersionId(version.getId())
                .jobType("REINDEX")
                .status(IngestionJobStatus.QUEUED)
                .attemptCount(0)
                .progressPercent(0)
                .createdAt(OffsetDateTime.now())
                .nextAttemptAt(OffsetDateTime.now())
                .build());

        auditEventService.record(
                "DOCUMENT_REINDEX_REQUESTED",
                document.getTenantId(),
                documentId,
                version.getId(),
                Map.of("jobId", job.getId(), "requestedVersion", nextVersion));
        dispatchAfterCommit(job.getId());
        return accepted(document, version, job);
    }

    static String indexAliasFor(UUID documentId, int versionNumber) {
        return "rag_chunks_" + documentId.toString().replace("-", "") + "_v" + versionNumber;
    }

    private String indexCollection() {
        String collection = properties.getQdrant().getCollectionName();
        if (collection == null || collection.isBlank()) {
            throw new IllegalStateException("enterprise.rag.qdrant.collection-name must be configured");
        }
        return collection.trim();
    }

    private DocumentAcceptedResponse accepted(DocumentRecord document, DocumentVersionRecord version, IngestionJobRecord job) {
        return DocumentAcceptedResponse.builder()
                .documentId(document.getId())
                .versionId(version.getId())
                .ingestionJobId(job != null ? job.getId() : null)
                .status(job != null ? job.getStatus().name() : document.getStatus().name())
                .build();
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize metadata", ex);
        }
    }

    private String currentEmbeddingModel() {
        return embeddingProviderRegistry.defaultProvider().modelId();
    }

    private Map<String, Object> reindexMetadata(DocumentRecord document, String resolvedTenant) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.putAll(readJsonMap(document.getSourceMetadataJson()));
        metadata.put("reindexRequestedByTenant", resolvedTenant);
        metadata.put("reindexRequestedAt", OffsetDateTime.now().toString());
        return metadata;
    }

    private Map<String, Object> readJsonMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = objectMapper.readValue(json, Map.class);
            return parsed == null ? Map.of() : parsed;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to deserialize metadata", ex);
        }
    }

    private Map<String, Object> parseMetadata(String sourceUri, String metadataJson) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceUri", sourceUri == null ? "" : sourceUri);
        if (metadataJson == null || metadataJson.isBlank()) {
            return metadata;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = objectMapper.readValue(metadataJson, Map.class);
            metadata.putAll(parsed);
            return metadata;
        } catch (Exception ex) {
            throw new IllegalArgumentException("metadataJson must be a valid JSON object", ex);
        }
    }

    private List<String> parseAccessTags(String tenantId, String accessTags) {
        java.util.LinkedHashSet<String> tags = new java.util.LinkedHashSet<>();
        tags.add(tenantId);
        if (accessTags == null || accessTags.isBlank()) {
            return List.copyOf(tags);
        }
        Arrays.stream(accessTags.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .forEach(tags::add);
        return List.copyOf(tags);
    }

    private void reserveTenantCapacity(String tenantId, long incomingFileSize, int accessTagCount) {
        EnterpriseRagProperties.Limits limits = properties.getTenants().getDefaultLimits();

        if (accessTagCount > limits.getMaxAccessTagsPerDocument()) {
            throw new QuotaExceededException(
                    "Access tag limit exceeded for tenant %s: maximum %d tags per document"
                            .formatted(tenantId, limits.getMaxAccessTagsPerDocument()));
        }

        long bytes = Math.max(incomingFileSize, 0L);
        OffsetDateTime now = OffsetDateTime.now();
        tenantUsageRepository.initialize(tenantId, now);
        int reserved = tenantUsageRepository.tryReserve(
                tenantId,
                bytes,
                limits.getMaxDocuments(),
                limits.getMaxTotalBytes(),
                now);
        if (reserved == 0) {
            throw new QuotaExceededException(
                    "Document or storage quota exceeded for tenant %s"
                            .formatted(tenantId));
        }
    }

    private void releaseTenantReservation(String tenantId, long incomingFileSize) {
        int released = tenantUsageRepository.releaseReservation(
                tenantId,
                Math.max(incomingFileSize, 0L),
                OffsetDateTime.now());
        if (released != 1) {
            throw new IllegalStateException("Tenant capacity reservation was lost before upload completion");
        }
    }

    private void releaseReservationAfterFailure(String tenantId, long bytes, Exception originalFailure) {
        try {
            releaseTenantReservation(tenantId, bytes);
        } catch (RuntimeException releaseFailure) {
            originalFailure.addSuppressed(releaseFailure);
            log.error("Failed to release tenant quota reservation", releaseFailure);
        }
    }

    private boolean isInFlight(IngestionJobRecord job) {
        if (job == null || job.getStatus() == null) {
            return false;
        }
        return switch (job.getStatus()) {
            case QUEUED, RUNNING, RETRYING -> true;
            default -> false;
        };
    }

    private void dispatchAfterCommit(UUID jobId) {
        if (!properties.getRuntime().executesIngestion()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            ingestionPipelineOrchestrator.submit(jobId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                ingestionPipelineOrchestrator.submit(jobId);
            }
        });
    }
}
