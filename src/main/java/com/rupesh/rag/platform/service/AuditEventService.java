package com.rupesh.rag.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.platform.entity.AuditEventRecord;
import com.rupesh.rag.platform.repository.AuditEventRecordRepository;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuditEventService {

    private final AuditEventRecordRepository repository;
    private final ObjectMapper objectMapper;

    public void record(String eventType, String tenantId, UUID documentId, UUID documentVersionId, Object payload) {
        repository.save(AuditEventRecord.builder()
                .eventType(eventType)
                .tenantId(tenantId)
                .documentId(documentId)
                .documentVersionId(documentVersionId)
                .payloadJson(toJson(payload))
                .createdAt(OffsetDateTime.now())
                .build());
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize audit payload", ex);
        }
    }
}
