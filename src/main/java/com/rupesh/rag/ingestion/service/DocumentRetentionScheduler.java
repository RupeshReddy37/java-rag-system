package com.rupesh.rag.ingestion.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnExpression("'${enterprise.rag.runtime.role:COMBINED}'.toUpperCase() != 'API'")
public class DocumentRetentionScheduler {

    private final DocumentDeletionService deletionService;

    @Scheduled(
            fixedDelayString = "${enterprise.rag.retention.purge-interval-ms:60000}",
            initialDelayString = "${enterprise.rag.retention.purge-interval-ms:60000}")
    public void purgeDueDocuments() {
        for (var documentId : deletionService.dueDocumentIds()) {
            try {
                deletionService.purge(documentId);
            } catch (RuntimeException ex) {
                log.error("Document retention purge failed for documentId={}", documentId, ex);
            }
        }
    }
}
