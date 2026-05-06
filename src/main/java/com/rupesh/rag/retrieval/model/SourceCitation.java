package com.rupesh.rag.retrieval.model;

import lombok.Builder;
import lombok.Value;

import java.util.UUID;

@Value
@Builder
public class SourceCitation {

    String citationId;
    UUID documentId;
    UUID chunkId;
    String sectionTitle;
    String subsectionTitle;
    Integer pageNumber;
    String fileName;
    String contentPreview;
}
