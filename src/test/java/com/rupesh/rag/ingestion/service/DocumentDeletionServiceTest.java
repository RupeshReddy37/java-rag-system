package com.rupesh.rag.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DocumentDeletionServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void requestDeletionArchivesImmediatelyAndCancelsActiveJobs() {
        Fixture fixture = new Fixture();
        UUID documentId = UUID.randomUUID();
        DocumentRecord document = fixture.document(documentId);
        when(fixture.documentRepository.findById(documentId)).thenReturn(Optional.of(document));

        fixture.service.requestDeletion(documentId, "tenant-a");

        assertThat(document.getStatus()).isEqualTo(DocumentLifecycleStatus.ARCHIVED);
        assertThat(document.getDeletionRequestedAt()).isNotNull();
        assertThat(document.getRetentionUntil()).isAfterOrEqualTo(document.getDeletionRequestedAt());
        verify(fixture.jobRepository).cancelActiveJobs(
                eq(documentId),
                eq(List.of(IngestionJobStatus.QUEUED, IngestionJobStatus.RUNNING, IngestionJobStatus.RETRYING)),
                eq(IngestionJobStatus.CANCELLED),
                any());
        verify(fixture.auditEventService).record(
                eq("DOCUMENT_DELETION_REQUESTED"), eq("tenant-a"), eq(documentId), any(), any());
    }

    @Test
    void purgeRemovesDerivedDataAndSourceObjectIdempotently() throws Exception {
        Fixture fixture = new Fixture();
        fixture.properties.getStorage().setArtifactPath(tempDir.toString());
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Path artifactPath = Files.writeString(tempDir.resolve("parsed.json"), "{}");
        DocumentRecord document = fixture.document(documentId);
        document.setDeletionRequestedAt(OffsetDateTime.now().minusDays(2));
        document.setRetentionUntil(OffsetDateTime.now().minusDays(1));
        DocumentVersionRecord version = DocumentVersionRecord.builder()
                .id(versionId)
                .documentId(documentId)
                .versionNumber(1)
                .indexAlias("rag_chunks_v1")
                .build();
        ExtractionArtifactRecord artifact = ExtractionArtifactRecord.builder()
                .documentId(documentId)
                .documentVersionId(versionId)
                .artifactPath(artifactPath.toString())
                .build();
        when(fixture.documentRepository.findByIdForUpdate(documentId)).thenReturn(Optional.of(document));
        when(fixture.versionRepository.findByDocumentIdOrderByVersionNumberDesc(documentId)).thenReturn(List.of(version));
        when(fixture.artifactRepository.findByDocumentVersionIdOrderByCreatedAtAsc(versionId)).thenReturn(List.of(artifact));

        fixture.service.purge(documentId);

        verify(fixture.vectorIndex).deleteDocumentVersion("rag_chunks_v1", versionId);
        verify(fixture.chunkMetadataRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.chunkRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.manifestRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.artifactRepository).deleteByDocumentVersionId(versionId);
        verify(fixture.documentStorage).delete(document.getStoragePath());
        verify(fixture.documentStorage).deleteArtifact(artifactPath.toString());
        assertThat(document.getDeletedAt()).isNotNull();
        assertThat(document.getActiveVersionId()).isNull();
        assertThat(version.getDeletedAt()).isNotNull();
    }

    private static final class Fixture {
        private final DocumentRecordRepository documentRepository = mock(DocumentRecordRepository.class);
        private final DocumentVersionRecordRepository versionRepository = mock(DocumentVersionRecordRepository.class);
        private final IngestionJobRecordRepository jobRepository = mock(IngestionJobRecordRepository.class);
        private final ExtractionArtifactRecordRepository artifactRepository = mock(ExtractionArtifactRecordRepository.class);
        private final ChunkRecordRepository chunkRepository = mock(ChunkRecordRepository.class);
        private final ChunkMetadataRecordRepository chunkMetadataRepository = mock(ChunkMetadataRecordRepository.class);
        private final EmbeddingManifestRecordRepository manifestRepository = mock(EmbeddingManifestRecordRepository.class);
        private final VectorIndex vectorIndex = mock(VectorIndex.class);
        private final DocumentStorage documentStorage = mock(DocumentStorage.class);
        private final EnterpriseRagProperties properties = new EnterpriseRagProperties();
        private final AuditEventService auditEventService = mock(AuditEventService.class);
        private final DocumentDeletionService service = new DocumentDeletionService(
                documentRepository,
                versionRepository,
                jobRepository,
                artifactRepository,
                chunkRepository,
                chunkMetadataRepository,
                manifestRepository,
                vectorIndex,
                documentStorage,
                properties,
                auditEventService);

        private Fixture() {
            properties.getRetention().setDocumentDeletionGraceSeconds(60);
        }

        private DocumentRecord document(UUID documentId) {
            return DocumentRecord.builder()
                    .id(documentId)
                    .tenantId("tenant-a")
                    .status(DocumentLifecycleStatus.READY)
                    .activeVersionId(UUID.randomUUID())
                    .storagePath("s3://bucket/tenant-a/document.pdf")
                    .build();
        }
    }
}
