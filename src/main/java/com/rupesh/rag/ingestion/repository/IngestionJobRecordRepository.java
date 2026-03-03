package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.model.IngestionJobStatus;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IngestionJobRecordRepository extends JpaRepository<IngestionJobRecord, UUID> {

    List<IngestionJobRecord> findByStatusInOrderByCreatedAtAsc(List<IngestionJobStatus> statuses);

    java.util.Optional<IngestionJobRecord> findFirstByDocumentIdOrderByCreatedAtDesc(UUID documentId);

    List<IngestionJobRecord> findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            List<IngestionJobStatus> statuses,
            OffsetDateTime nextAttemptAt);

    List<IngestionJobRecord> findTop20ByStatusAndStartedAtBeforeOrderByStartedAtAsc(
            IngestionJobStatus status,
            OffsetDateTime startedAtBefore);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update IngestionJobRecord job
               set job.status = :runningStatus,
                   job.attemptCount = job.attemptCount + 1,
                   job.startedAt = :startedAt,
                   job.completedAt = null,
                   job.failureReason = null,
                   job.nextAttemptAt = null
             where job.id = :jobId
               and job.status in :eligibleStatuses
               and (job.nextAttemptAt is null or job.nextAttemptAt <= :eligibleAt)
            """)
    int claimJob(
            @Param("jobId") UUID jobId,
            @Param("runningStatus") IngestionJobStatus runningStatus,
            @Param("eligibleStatuses") List<IngestionJobStatus> eligibleStatuses,
            @Param("startedAt") OffsetDateTime startedAt,
            @Param("eligibleAt") OffsetDateTime eligibleAt);
}
