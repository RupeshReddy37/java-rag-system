package com.rupesh.rag.platform.repository;

import com.rupesh.rag.platform.entity.AuditEventRecord;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditEventRecordRepository extends JpaRepository<AuditEventRecord, UUID> {

    List<AuditEventRecord> findTop100ByTenantIdOrderByCreatedAtDesc(String tenantId);
}
