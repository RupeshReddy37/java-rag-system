package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentRecordRepository extends JpaRepository<DocumentRecord, UUID> {

    Optional<DocumentRecord> findByTenantIdAndSha256Hash(String tenantId, String sha256Hash);

    Optional<DocumentRecord> findFirstByTenantIdOrderByUploadedAtDesc(String tenantId);

    Optional<DocumentRecord> findFirstByTenantIdAndStatusOrderByUploadedAtDesc(String tenantId, DocumentLifecycleStatus status);

    Optional<DocumentRecord> findFirstByStatusOrderByUploadedAtDesc(DocumentLifecycleStatus status);

    long countByTenantId(String tenantId);

    @Query("select coalesce(sum(d.fileSize), 0) from DocumentRecord d where d.tenantId = :tenantId")
    long sumFileSizeByTenantId(String tenantId);
}
