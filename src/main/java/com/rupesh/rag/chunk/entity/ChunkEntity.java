package com.rupesh.rag.chunk.entity;

import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "legacy_chunks")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChunkEntity {

    @Id
    private UUID chunkId;

    private UUID documentId;

    @Column(columnDefinition = "TEXT")
    private String content;
}
