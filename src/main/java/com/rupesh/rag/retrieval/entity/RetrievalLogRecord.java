package com.rupesh.rag.retrieval.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "retrieval_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetrievalLogRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 128)
    private String tenantId;

    @Column(nullable = false)
    private UUID documentId;

    @Column(nullable = false)
    private UUID documentVersionId;

    private UUID conversationId;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String rawQuery;

    @Column(columnDefinition = "TEXT")
    private String rewrittenQuery;

    @Column(columnDefinition = "TEXT")
    private String normalizedQuery;

    @Column(columnDefinition = "TEXT")
    private String expandedQuery;

    @Column(nullable = false)
    private Integer denseCandidateCount;

    @Column(nullable = false)
    private Integer lexicalCandidateCount;

    @Column(nullable = false)
    private Integer finalChunkCount;

    @Column(name = "top_k", nullable = false)
    private Integer topK;

    private Long embedMs;

    private Long denseSearchMs;

    private Long lexicalSearchMs;

    private Long rerankMs;

    private Long generateMs;

    private Long totalMs;

    @Column(length = 128)
    private String rerankerProvider;

    @Column(length = 128)
    private String indexAlias;

    @Column(nullable = false)
    private Boolean success;

    @Column(columnDefinition = "TEXT")
    private String failureReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String accessTagsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String appliedFiltersJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String diagnosticsJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String citationsJson;

    private OffsetDateTime createdAt;
}
