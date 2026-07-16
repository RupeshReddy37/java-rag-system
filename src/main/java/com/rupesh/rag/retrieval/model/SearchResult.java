package com.rupesh.rag.retrieval.model;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class SearchResult {

    RetrievedChunk chunk;
    double score;
}
