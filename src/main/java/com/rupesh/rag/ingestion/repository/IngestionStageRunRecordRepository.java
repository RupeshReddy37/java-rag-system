package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.IngestionStageRunRecord;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IngestionStageRunRecordRepository extends JpaRepository<IngestionStageRunRecord, UUID> {

    List<IngestionStageRunRecord> findByIngestionJobIdOrderByStartedAtAsc(UUID ingestionJobId);

    List<IngestionStageRunRecord> findByTenantIdAndIngestionJobIdOrderByStartedAtAsc(
            String tenantId,
            UUID ingestionJobId);
}
