package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.indexing.repository.ChunkRecordRepository;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.model.DocumentVersionStatus;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import com.rupesh.rag.platform.service.AuditEventService;
import com.rupesh.rag.platform.service.PlatformMetricsRecorder;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnExpression("'${enterprise.rag.runtime.role:COMBINED}'.toUpperCase() != 'API'")
public class IndexReconciliationScheduler {

    private final DocumentVersionRecordRepository versionRepository;
    private final ChunkRecordRepository chunkRepository;
    private final VectorIndex vectorIndex;
    private final AuditEventService auditEventService;
    private final PlatformMetricsRecorder metricsRecorder;
    private final EnterpriseRagProperties properties;

    @Scheduled(
            fixedDelayString = "${enterprise.rag.reconciliation.interval-ms:300000}",
            initialDelayString = "${enterprise.rag.reconciliation.initial-delay-ms:60000}")
    public void reconcileReadyVersions() {
        List<DocumentVersionRecord> versions = versionRepository.findByStatusOrderByCreatedAtAsc(
                DocumentVersionStatus.READY,
                PageRequest.of(0, Math.max(1, Math.min(1000, properties.getReconciliation().getBatchSize()))));
        versions.forEach(this::reconcile);
    }

    private void reconcile(DocumentVersionRecord version) {
        long relationalCount = chunkRepository.countByDocumentVersionId(version.getId());
        long vectorCount = vectorIndex.countDocumentVersion(version.getIndexAlias(), version.getId());
        long expectedCount = version.getTotalChunks() == null ? relationalCount : version.getTotalChunks();
        boolean consistent = relationalCount == expectedCount && vectorCount == expectedCount;
        metricsRecorder.recordReconciliation(
                consistent ? "CONSISTENT" : "DRIFT",
                relationalCount,
                vectorCount);
        if (!consistent) {
            auditEventService.record(
                    "INDEX_RECONCILIATION_DRIFT",
                    version.getTenantId(),
                    version.getDocumentId(),
                    version.getId(),
                    Map.of(
                            "expectedChunks", expectedCount,
                            "relationalChunks", relationalCount,
                            "vectorChunks", vectorCount,
                            "indexAlias", version.getIndexAlias()));
        }
    }

}
