package com.rupesh.rag.platform.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "tenant_usage")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TenantUsageRecord {

    @Id
    @Column(length = 128)
    private String tenantId;

    @Builder.Default
    @Column(nullable = false)
    private Long documentCount = 0L;

    @Builder.Default
    @Column(nullable = false)
    private Long storageBytes = 0L;

    @Builder.Default
    @Column(nullable = false)
    private Long reservedDocumentCount = 0L;

    @Builder.Default
    @Column(nullable = false)
    private Long reservedStorageBytes = 0L;

    @Version
    @Column(nullable = false)
    private Long rowVersion;

    @Column(nullable = false)
    private OffsetDateTime updatedAt;
}
