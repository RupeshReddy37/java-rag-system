package com.rupesh.rag.document.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "legacy_document_metadata")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentMetadataEntity {

    @Id
    private UUID documentId;

    private String fileName;

    private String mimeType;

    private Integer pageCount;

    private LocalDateTime uploadDate;

    private Integer totalSections;

    private Integer totalChunks;

    private Double avgChunkSize;

    private Integer maxChunkSize;

    private Integer minChunkSize;

    private Long processingTimeMs;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> metrics;
}
