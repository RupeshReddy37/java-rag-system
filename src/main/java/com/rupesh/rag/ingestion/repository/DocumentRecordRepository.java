package com.rupesh.rag.ingestion.repository;

import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.model.DocumentLifecycleStatus;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import java.time.OffsetDateTime;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface DocumentRecordRepository extends JpaRepository<DocumentRecord, UUID> {

    @Query("""
            select document
              from DocumentRecord document
             where document.tenantId = :tenantId
               and document.sha256Hash = :sha256Hash
               and document.deletedAt is null
            """)
    Optional<DocumentRecord> findByTenantIdAndSha256Hash(
            @Param("tenantId") String tenantId,
            @Param("sha256Hash") String sha256Hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select document from DocumentRecord document where document.id = :documentId")
    Optional<DocumentRecord> findByIdForUpdate(@Param("documentId") UUID documentId);

    Optional<DocumentRecord> findFirstByTenantIdOrderByUploadedAtDesc(String tenantId);

    Optional<DocumentRecord> findFirstByTenantIdAndStatusOrderByUploadedAtDesc(String tenantId, DocumentLifecycleStatus status);

    Optional<DocumentRecord> findFirstByStatusOrderByUploadedAtDesc(DocumentLifecycleStatus status);

    List<DocumentRecord> findByTenantIdAndStatusOrderByUploadedAtDesc(
            String tenantId,
            DocumentLifecycleStatus status);

    long countByTenantId(String tenantId);

    @Query("select coalesce(sum(d.fileSize), 0) from DocumentRecord d where d.tenantId = :tenantId")
    long sumFileSizeByTenantId(String tenantId);

    @Query("""
            select document
              from DocumentRecord document
             where document.deletionRequestedAt is not null
               and document.retentionUntil <= :now
               and document.deletedAt is null
             order by document.retentionUntil, document.id
            """)
    List<DocumentRecord> findDeletionDue(
            @Param("now") OffsetDateTime now,
            Pageable pageable);
}
