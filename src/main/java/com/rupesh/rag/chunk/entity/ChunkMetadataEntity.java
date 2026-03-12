package com.rupesh.rag.chunk.entity;

import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "legacy_chunks_metadata")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChunkMetadataEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID documentId;

    private UUID chunkId;

    private Integer chunkIndex;

    private Integer pageNumber;

    @Column(columnDefinition = "TEXT")
    private String sectionTitle;

    @Column(columnDefinition = "TEXT")
    private String subsectionTitle;

    @Column(columnDefinition = "TEXT")
    private String chunkText;

    private Integer tokenCount;

    private String documentHash;

    private String qdrantPointId;
}
