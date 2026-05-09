package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface IngestionJobRecordRepository
        extends JpaRepository<IngestionJobRecord, UUID>, IngestionJobClaimRepository {

    List<IngestionJobRecord> findByStatusInOrderByCreatedAtAsc(List<IngestionJobStatus> statuses);

    java.util.Optional<IngestionJobRecord> findFirstByDocumentIdOrderByCreatedAtDesc(UUID documentId);

    java.util.Optional<IngestionJobRecord> findFirstByTenantIdAndDocumentIdOrderByCreatedAtDesc(
            String tenantId,
            UUID documentId);

    boolean existsByDocumentIdAndStatusIn(UUID documentId, List<IngestionJobStatus> statuses);

    List<IngestionJobRecord> findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            List<IngestionJobStatus> statuses,
            OffsetDateTime nextAttemptAt);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select job
              from IngestionJobRecord job
             where job.status = :status
               and job.deletedAt is null
               and ((job.leaseExpiresAt is not null and job.leaseExpiresAt <= :now)
                    or (job.leaseExpiresAt is null and job.startedAt < :legacyCutoff))
             order by coalesce(job.leaseExpiresAt, job.startedAt), job.id
            """)
    List<IngestionJobRecord> findExpiredRunningJobs(
            @Param("status") IngestionJobStatus status,
            @Param("now") OffsetDateTime now,
            @Param("legacyCutoff") OffsetDateTime legacyCutoff,
            org.springframework.data.domain.Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update IngestionJobRecord job
               set job.status = :runningStatus,
                   job.attemptCount = job.attemptCount + 1,
                   job.startedAt = :startedAt,
                   job.completedAt = null,
                   job.failureReason = null,
                   job.failureCode = null,
                   job.nextAttemptAt = null,
                   job.leaseOwner = :leaseOwner,
                   job.leaseExpiresAt = :leaseExpiresAt,
                   job.heartbeatAt = :startedAt,
                   job.executionEpoch = job.executionEpoch + 1,
                   job.rowVersion = job.rowVersion + 1
             where job.id = :jobId
               and job.status in :eligibleStatuses
               and (job.nextAttemptAt is null or job.nextAttemptAt <= :eligibleAt)
            """)
    int claimJob(
            @Param("jobId") UUID jobId,
            @Param("runningStatus") IngestionJobStatus runningStatus,
            @Param("eligibleStatuses") List<IngestionJobStatus> eligibleStatuses,
            @Param("startedAt") OffsetDateTime startedAt,
            @Param("eligibleAt") OffsetDateTime eligibleAt,
            @Param("leaseOwner") String leaseOwner,
            @Param("leaseExpiresAt") OffsetDateTime leaseExpiresAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update IngestionJobRecord job
               set job.heartbeatAt = :heartbeatAt,
                   job.leaseExpiresAt = :leaseExpiresAt,
                   job.progressPercent = coalesce(:progressPercent, job.progressPercent)
             where job.id = :jobId
               and job.status = :runningStatus
               and job.leaseOwner = :leaseOwner
               and job.executionEpoch = :executionEpoch
            """)
    int renewLease(
            @Param("jobId") UUID jobId,
            @Param("runningStatus") IngestionJobStatus runningStatus,
            @Param("leaseOwner") String leaseOwner,
            @Param("executionEpoch") long executionEpoch,
            @Param("heartbeatAt") OffsetDateTime heartbeatAt,
            @Param("leaseExpiresAt") OffsetDateTime leaseExpiresAt,
            @Param("progressPercent") Integer progressPercent);

    @Query("""
            select count(job) > 0
              from IngestionJobRecord job
             where job.id = :jobId
               and job.status = :runningStatus
               and job.leaseOwner = :leaseOwner
               and job.executionEpoch = :executionEpoch
               and job.leaseExpiresAt > :now
            """)
    boolean hasActiveLease(
            @Param("jobId") UUID jobId,
            @Param("runningStatus") IngestionJobStatus runningStatus,
            @Param("leaseOwner") String leaseOwner,
            @Param("executionEpoch") long executionEpoch,
            @Param("now") OffsetDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update IngestionJobRecord job
               set job.status = :cancelledStatus,
                   job.completedAt = :cancelledAt,
                   job.nextAttemptAt = null,
                   job.leaseOwner = null,
                   job.leaseExpiresAt = null,
                   job.heartbeatAt = null,
                   job.failureCode = 'DOCUMENT_DELETED',
                   job.failureReason = 'Cancelled because document deletion was requested'
             where job.documentId = :documentId
               and job.status in :activeStatuses
            """)
    int cancelActiveJobs(
            @Param("documentId") UUID documentId,
            @Param("activeStatuses") List<IngestionJobStatus> activeStatuses,
            @Param("cancelledStatus") IngestionJobStatus cancelledStatus,
            @Param("cancelledAt") OffsetDateTime cancelledAt);
}
