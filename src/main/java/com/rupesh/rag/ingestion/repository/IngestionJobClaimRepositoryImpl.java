package com.rupesh.rag.ingestion.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
public class IngestionJobClaimRepositoryImpl implements IngestionJobClaimRepository {

    private static final String CLAIM_SQL = """
            WITH candidates AS (
                SELECT id
                  FROM ingestion_jobs
                 WHERE status IN ('QUEUED', 'RETRYING')
                   AND (next_attempt_at IS NULL OR next_attempt_at <= :claimedAt)
                   AND deleted_at IS NULL
                 ORDER BY created_at, id
                 FOR UPDATE SKIP LOCKED
                 LIMIT :claimLimit
            )
            UPDATE ingestion_jobs job
               SET status = 'RUNNING',
                   attempt_count = job.attempt_count + 1,
                   started_at = :claimedAt,
                   completed_at = NULL,
                   failure_reason = NULL,
                   failure_code = NULL,
                   next_attempt_at = NULL,
                   lease_owner = :leaseOwner,
                   lease_expires_at = :leaseExpiresAt,
                   heartbeat_at = :claimedAt,
                   execution_epoch = job.execution_epoch + 1,
                   row_version = job.row_version + 1
              FROM candidates
             WHERE job.id = candidates.id
            RETURNING job.id
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    @Transactional
    public List<UUID> claimNextJobs(
            String leaseOwner,
            OffsetDateTime claimedAt,
            OffsetDateTime leaseExpiresAt,
            int limit) {
        if (leaseOwner == null || leaseOwner.isBlank()) {
            throw new IllegalArgumentException("leaseOwner must not be blank");
        }
        if (claimedAt == null || leaseExpiresAt == null || !leaseExpiresAt.isAfter(claimedAt)) {
            throw new IllegalArgumentException("leaseExpiresAt must be after claimedAt");
        }
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("limit must be between 1 and 100");
        }

        return jdbcTemplate.query(
                CLAIM_SQL,
                Map.of(
                        "leaseOwner", leaseOwner,
                        "claimedAt", claimedAt,
                        "leaseExpiresAt", leaseExpiresAt,
                        "claimLimit", limit),
                (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class));
    }
}
