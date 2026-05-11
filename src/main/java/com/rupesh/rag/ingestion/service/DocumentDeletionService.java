package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.common.exception.ResourceNotFoundException;
import com.rupesh.rag.indexing.repository.ChunkMetadataRecordRepository;
import com.rupesh.rag.indexing.repository.ChunkRecordRepository;
import com.rupesh.rag.indexing.repository.EmbeddingManifestRecordRepository;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.entity.ExtractionArtifactRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.ingestion.repository.ExtractionArtifactRecordRepository;
import com.rupesh.rag.ingestion.repository.IngestionJobRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.storage.spi.DocumentStorage;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class DocumentDeletionService {

    private final DocumentRecordRepository documentRepository;
    private final DocumentVersionRecordRepository versionRepository;
    private final IngestionJobRecordRepository jobRepository;
    private final ExtractionArtifactRecordRepository artifactRepository;
    private final ChunkRecordRepository chunkRepository;
    private final ChunkMetadataRecordRepository chunkMetadataRepository;
    private final EmbeddingManifestRecordRepository manifestRepository;
    private final VectorIndex vectorIndex;
    private final DocumentStorage documentStorage;
    private final EnterpriseRagProperties properties;
    private final AuditEventService auditEventService;
    private TransactionTemplate transactionTemplate;

    @Autowired
    void setTransactionTemplate(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional
    public void requestDeletion(UUID documentId, String tenantId) {
        DocumentRecord document = documentRepository.findById(documentId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + documentId));
        if (!document.getTenantId().equals(tenantId)) {
            throw new AccessDeniedException("Requested tenant does not own the target document");
        }
        if (document.getDeletionRequestedAt() != null) {
            return;
        }

        OffsetDateTime now = OffsetDateTime.now();
        document.setStatus(DocumentLifecycleStatus.ARCHIVED);
        document.setDeletionRequestedAt(now);
        document.setRetentionUntil(now.plusSeconds(Math.max(0, properties.getRetention().getDocumentDeletionGraceSeconds())));
        jobRepository.cancelActiveJobs(
                documentId,
                List.of(IngestionJobStatus.QUEUED, IngestionJobStatus.RUNNING, IngestionJobStatus.RETRYING),
                IngestionJobStatus.CANCELLED,
                now);
        auditEventService.record(
                "DOCUMENT_DELETION_REQUESTED",
                tenantId,
                documentId,
                document.getActiveVersionId(),
                Map.of("purgeAfter", document.getRetentionUntil()));
    }

    @Transactional(readOnly = true)
    public List<UUID> dueDocumentIds() {
        int batchSize = Math.max(1, Math.min(100, properties.getRetention().getPurgeBatchSize()));
        return documentRepository.findDeletionDue(OffsetDateTime.now(), PageRequest.of(0, batchSize)).stream()
                .map(DocumentRecord::getId)
                .toList();
    }

    public void purge(UUID documentId) {
        PurgeContext context = inTransaction(() -> claimPurge(documentId));
        if (context == null) {
            return;
        }
        for (VersionPurge version : context.versions()) {
            vectorIndex.deleteDocumentVersion(version.indexAlias(), version.versionId());
            version.artifactPaths().forEach(documentStorage::deleteArtifact);
        }
        documentStorage.delete(context.storagePath());
        inTransaction(() -> {
            finalizePurge(context);
            return null;
        });
    }

    private PurgeContext claimPurge(UUID documentId) {
        DocumentRecord document = documentRepository.findByIdForUpdate(documentId).orElse(null);
        OffsetDateTime now = OffsetDateTime.now();
        if (document == null
                || document.getDeletedAt() != null
                || document.getDeletionRequestedAt() == null
                || (document.getRetentionUntil() != null && document.getRetentionUntil().isAfter(now))
                || (document.getPurgeLeaseExpiresAt() != null && document.getPurgeLeaseExpiresAt().isAfter(now))) {
            return null;
        }
        String workerId = properties.getIngestion().getWorkerId();
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalStateException("enterprise.rag.ingestion.worker-id must not be blank");
        }
        String purgeOwner = workerId + ":" + UUID.randomUUID();
        document.setPurgeLeaseOwner(purgeOwner);
        document.setPurgeLeaseExpiresAt(now.plusSeconds(Math.max(1, properties.getRetention().getPurgeLeaseSeconds())));
        List<DocumentVersionRecord> versions = versionRepository.findByDocumentIdOrderByVersionNumberDesc(documentId);
        List<VersionPurge> versionPurges = versions.stream()
                .map(version -> new VersionPurge(
                        version.getId(),
                        version.getIndexAlias(),
                        artifactRepository.findByDocumentVersionIdOrderByCreatedAtAsc(version.getId()).stream()
                                .map(ExtractionArtifactRecord::getArtifactPath)
                                .toList()))
                .toList();
        return new PurgeContext(
                document.getId(),
                document.getTenantId(),
                document.getStoragePath(),
                purgeOwner,
                versionPurges);
    }

    private void finalizePurge(PurgeContext context) {
        DocumentRecord document = documentRepository.findByIdForUpdate(context.documentId())
                .orElseThrow(() -> new ResourceNotFoundException("Document not found: " + context.documentId()));
        if (!context.purgeOwner().equals(document.getPurgeLeaseOwner())) {
            throw new IllegalStateException("Document purge lease was lost");
        }
        OffsetDateTime now = OffsetDateTime.now();
        List<DocumentVersionRecord> versions = versionRepository.findByDocumentIdOrderByVersionNumberDesc(context.documentId());
        for (DocumentVersionRecord version : versions) {
            artifactRepository.deleteByDocumentVersionId(version.getId());
            manifestRepository.deleteByDocumentVersionId(version.getId());
            chunkMetadataRepository.deleteByDocumentVersionId(version.getId());
            chunkRepository.deleteByDocumentVersionId(version.getId());
            version.setDeletedAt(now);
            version.setRetiredAt(now);
        }
        document.setDeletedAt(now);
        document.setActiveVersionId(null);
        document.setPurgeLeaseOwner(null);
        document.setPurgeLeaseExpiresAt(null);
        auditEventService.record(
                "DOCUMENT_PURGED",
                context.tenantId(),
                context.documentId(),
                null,
                Map.of("versionCount", versions.size(), "purgedAt", now));
    }

    private <T> T inTransaction(Supplier<T> work) {
        return transactionTemplate == null ? work.get() : transactionTemplate.execute(status -> work.get());
    }

    private record PurgeContext(
            UUID documentId,
            String tenantId,
            String storagePath,
            String purgeOwner,
            List<VersionPurge> versions) {
    }

    private record VersionPurge(UUID versionId, String indexAlias, List<String> artifactPaths) {
    }
}
