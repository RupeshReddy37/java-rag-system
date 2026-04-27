package com.rupesh.rag.platform.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.api.document.dto.DocumentAcceptedResponse;
import com.rupesh.rag.common.exception.IdempotencyConflictException;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final int LOCK_MINUTES = 15;
    private static final int RETENTION_HOURS = 24;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public DocumentAcceptedResponse execute(
            String tenantId,
            String operation,
            String idempotencyKey,
            String requestHash,
            Callable<DocumentAcceptedResponse> action) throws IOException {
        validateKey(idempotencyKey);
        OffsetDateTime now = OffsetDateTime.now();
        UUID recordId = UUID.randomUUID();
        Map<String, Object> parameters = parameters(
                recordId, tenantId, operation, idempotencyKey.trim(), requestHash, now);
        int inserted = jdbcTemplate.update("""
                INSERT INTO idempotency_records (
                    id, tenant_id, idempotency_key, operation, request_hash, status,
                    locked_until, expires_at, created_at, updated_at, row_version)
                VALUES (
                    :id, :tenantId, :idempotencyKey, :operation, :requestHash, 'PROCESSING',
                    :lockedUntil, :expiresAt, :now, :now, 0)
                ON CONFLICT (tenant_id, operation, idempotency_key) DO NOTHING
                """, parameters);
        if (inserted == 0) {
            ExistingRecord existing = load(tenantId, operation, idempotencyKey.trim());
            if (!existing.requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException("Idempotency-Key was already used for a different request");
            }
            if ("COMPLETED".equals(existing.status()) && existing.responseJson() != null) {
                return readResponse(existing.responseJson());
            }
            int reclaimed = jdbcTemplate.update("""
                    UPDATE idempotency_records
                       SET status = 'PROCESSING', locked_until = :lockedUntil, expires_at = :expiresAt,
                           updated_at = :now, row_version = row_version + 1
                     WHERE tenant_id = :tenantId AND operation = :operation
                       AND idempotency_key = :idempotencyKey AND request_hash = :requestHash
                       AND (status = 'FAILED' OR locked_until < :now OR expires_at < :now)
                    """, parameters);
            if (reclaimed == 0) {
                throw new IdempotencyConflictException("An operation with this Idempotency-Key is already in progress");
            }
        }

        try {
            DocumentAcceptedResponse response = action.call();
            complete(tenantId, operation, idempotencyKey.trim(), response, now);
            return response;
        } catch (IOException ex) {
            fail(tenantId, operation, idempotencyKey.trim());
            throw ex;
        } catch (RuntimeException ex) {
            fail(tenantId, operation, idempotencyKey.trim());
            throw ex;
        } catch (Exception ex) {
            fail(tenantId, operation, idempotencyKey.trim());
            throw new IllegalStateException("Idempotent operation failed", ex);
        }
    }

    private void complete(
            String tenantId,
            String operation,
            String key,
            DocumentAcceptedResponse response,
            OffsetDateTime now) {
        try {
            jdbcTemplate.update("""
                    UPDATE idempotency_records
                       SET status = 'COMPLETED', response_json = CAST(:responseJson AS jsonb),
                           resource_id = :resourceId, completed_at = :now, locked_until = NULL,
                           updated_at = :now, row_version = row_version + 1
                     WHERE tenant_id = :tenantId AND operation = :operation AND idempotency_key = :idempotencyKey
                    """, Map.of(
                    "responseJson", objectMapper.writeValueAsString(response),
                    "resourceId", response.getDocumentId(),
                    "now", now,
                    "tenantId", tenantId,
                    "operation", operation,
                    "idempotencyKey", key));
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to persist idempotent response", ex);
        }
    }

    private void fail(String tenantId, String operation, String key) {
        jdbcTemplate.update("""
                UPDATE idempotency_records
                   SET status = 'FAILED', locked_until = NULL, updated_at = :now,
                       row_version = row_version + 1
                 WHERE tenant_id = :tenantId AND operation = :operation AND idempotency_key = :idempotencyKey
                """, Map.of(
                "now", OffsetDateTime.now(),
                "tenantId", tenantId,
                "operation", operation,
                "idempotencyKey", key));
    }

    private ExistingRecord load(String tenantId, String operation, String key) {
        return jdbcTemplate.queryForObject("""
                SELECT request_hash, status, response_json::text AS response_json
                  FROM idempotency_records
                 WHERE tenant_id = :tenantId AND operation = :operation AND idempotency_key = :idempotencyKey
                """, Map.of("tenantId", tenantId, "operation", operation, "idempotencyKey", key),
                (resultSet, rowNumber) -> new ExistingRecord(
                        resultSet.getString("request_hash"),
                        resultSet.getString("status"),
                        resultSet.getString("response_json")));
    }

    private DocumentAcceptedResponse readResponse(String json) {
        try {
            return objectMapper.readValue(json, DocumentAcceptedResponse.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to read persisted idempotent response", ex);
        }
    }

    private Map<String, Object> parameters(
            UUID id,
            String tenantId,
            String operation,
            String key,
            String requestHash,
            OffsetDateTime now) {
        return Map.of(
                "id", id,
                "tenantId", tenantId,
                "operation", operation,
                "idempotencyKey", key,
                "requestHash", requestHash,
                "now", now,
                "lockedUntil", now.plusMinutes(LOCK_MINUTES),
                "expiresAt", now.plusHours(RETENTION_HOURS));
    }

    private void validateKey(String key) {
        if (key == null || key.isBlank() || key.length() > 256) {
            throw new IllegalArgumentException("Idempotency-Key must contain between 1 and 256 characters");
        }
    }

    private record ExistingRecord(String requestHash, String status, String responseJson) {
    }
}
