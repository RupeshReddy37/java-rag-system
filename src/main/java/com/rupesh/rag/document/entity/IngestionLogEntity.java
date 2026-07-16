package com.rupesh.rag.document.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "legacy_ingestion_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestionLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID documentId;

    @Enumerated(EnumType.STRING)
    private IngestionStage stage;

    @Enumerated(EnumType.STRING)
    private IngestionLogStatus status;

    @Column(columnDefinition = "TEXT")
    private String message;

    private LocalDateTime createdAt;
}
