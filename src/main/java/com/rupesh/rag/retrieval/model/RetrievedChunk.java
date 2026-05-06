package com.rupesh.rag.retrieval.model;

import lombok.Builder;
import lombok.Data;

import java.util.UUID;

@Data
@Builder
public class RetrievedChunk {

    private UUID chunkId;
    private UUID documentId;
    private UUID documentVersionId;
    private Integer chunkIndex;
    private String sectionTitle;
    private String subsectionTitle;
    private Integer pageNumber;
    private String fileName;
    private String documentTitle;
    private String content;
    private double vectorScore;
    private double rerankScore;
    private boolean neighborExpanded;
}
