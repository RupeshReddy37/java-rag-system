package com.rupesh.rag.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.indexing.entity.ChunkRecord;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.entity.IngestionJobRecord;
import com.rupesh.rag.ingestion.entity.IngestionStageRunRecord;
import com.rupesh.rag.ingestion.repository.IngestionJobClaimRepository;
import com.rupesh.rag.platform.entity.TenantUsageRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Version;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ProductionPersistenceMappingTest {

    @Test
    void mutableAggregateRecordsUseOptimisticVersions() throws Exception {
        assertVersioned(DocumentRecord.class);
        assertVersioned(DocumentVersionRecord.class);
        assertVersioned(IngestionJobRecord.class);
        assertVersioned(IngestionStageRunRecord.class);
        assertVersioned(TenantUsageRecord.class);
    }

    @Test
    void childTenantColumnsAreReadOnlyBecausePostgresDerivesThem() throws Exception {
        assertReadOnlyTenant(DocumentVersionRecord.class);
        assertReadOnlyTenant(IngestionJobRecord.class);
        assertReadOnlyTenant(IngestionStageRunRecord.class);
        assertReadOnlyTenant(ChunkRecord.class);
    }

    @Test
    void durableCounterAndLeaseDefaultsAreSafeForExistingBuilders() {
        TenantUsageRecord usage = TenantUsageRecord.builder().tenantId("tenant-a").build();
        IngestionJobRecord job = IngestionJobRecord.builder().build();

        assertThat(usage.getDocumentCount()).isZero();
        assertThat(usage.getStorageBytes()).isZero();
        assertThat(usage.getReservedDocumentCount()).isZero();
        assertThat(usage.getReservedStorageBytes()).isZero();
        assertThat(job.getExecutionEpoch()).isZero();
    }

    @Test
    void postgresClaimContractIsAtomicAndSkipLocked() throws Exception {
        assertThat(IngestionJobClaimRepository.class.getMethod(
                        "claimNextJobs",
                        String.class,
                        java.time.OffsetDateTime.class,
                        java.time.OffsetDateTime.class,
                        int.class))
                .isNotNull();

        String implementation = Files.readString(Path.of(
                "src/main/java/com/rupesh/rag/ingestion/repository/IngestionJobClaimRepositoryImpl.java"));
        assertThat(implementation)
                .contains("FOR UPDATE SKIP LOCKED")
                .contains("execution_epoch = job.execution_epoch + 1")
                .contains("RETURNING job.id");
    }

    private static void assertVersioned(Class<?> entityType) throws Exception {
        assertThat(entityType.getDeclaredField("rowVersion").getAnnotation(Version.class)).isNotNull();
    }

    private static void assertReadOnlyTenant(Class<?> entityType) throws Exception {
        Column column = entityType.getDeclaredField("tenantId").getAnnotation(Column.class);
        assertThat(column.insertable()).isFalse();
        assertThat(column.updatable()).isFalse();
    }
}
