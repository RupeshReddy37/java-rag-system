package com.rupesh.rag.chunk.model;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ChunkSlice {

    private final String content;
    private final String sectionTitle;
    private final String subsectionTitle;
    private final Integer pageNumber;
    private final String contentKind;
    private final String sectionPath;
    private final int tokenCount;
}
