package com.rupesh.rag.platform.repository;

import com.rupesh.rag.platform.entity.TenantUsageRecord;
import java.time.OffsetDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TenantUsageRecordRepository extends JpaRepository<TenantUsageRecord, String> {

    @Transactional
    @Modifying
    @Query(value = """
            insert into tenant_usage (
                tenant_id, document_count, storage_bytes,
                reserved_document_count, reserved_storage_bytes,
                row_version, updated_at)
            values (:tenantId, 0, 0, 0, 0, 0, :updatedAt)
            on conflict (tenant_id) do nothing
            """, nativeQuery = true)
    int initialize(
            @Param("tenantId") String tenantId,
            @Param("updatedAt") OffsetDateTime updatedAt);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update TenantUsageRecord usage
               set usage.reservedDocumentCount = usage.reservedDocumentCount + 1,
                   usage.reservedStorageBytes = usage.reservedStorageBytes + :bytes,
                   usage.rowVersion = usage.rowVersion + 1,
                   usage.updatedAt = :updatedAt
             where usage.tenantId = :tenantId
               and usage.documentCount + usage.reservedDocumentCount < :maxDocuments
               and usage.storageBytes + usage.reservedStorageBytes + :bytes <= :maxStorageBytes
            """)
    int tryReserve(
            @Param("tenantId") String tenantId,
            @Param("bytes") long bytes,
            @Param("maxDocuments") long maxDocuments,
            @Param("maxStorageBytes") long maxStorageBytes,
            @Param("updatedAt") OffsetDateTime updatedAt);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update TenantUsageRecord usage
               set usage.reservedDocumentCount = usage.reservedDocumentCount - 1,
                   usage.reservedStorageBytes = usage.reservedStorageBytes - :bytes,
                   usage.rowVersion = usage.rowVersion + 1,
                   usage.updatedAt = :updatedAt
             where usage.tenantId = :tenantId
               and usage.reservedDocumentCount > 0
               and usage.reservedStorageBytes >= :bytes
            """)
    int releaseReservation(
            @Param("tenantId") String tenantId,
            @Param("bytes") long bytes,
            @Param("updatedAt") OffsetDateTime updatedAt);
}
