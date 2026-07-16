package com.rupesh.rag.retrieval.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "legacy_retrieval_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetrievalLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(columnDefinition = "TEXT")
    private String query;

    @Column(columnDefinition = "TEXT")
    private String expandedQuery;

    @Column(columnDefinition = "TEXT")
    private String rewrittenQuery;

    private String intent;

    private String topic;

    private Integer candidateCount;

    private Integer finalChunkCount;

    private Integer topK;

    private Long querryMs;

    private Long embedMs;

    private Long searchMs;

    private Long rerankMs;

    private Long generateMs;

    private Long totalMs;

    @Column(columnDefinition = "TEXT")
    private String documentIds;

    private LocalDateTime createdAt;
}
