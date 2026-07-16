package com.rupesh.rag.retrieval.model;

import lombok.Builder;
import lombok.Value;

import java.util.List;

@Value
@Builder
public class RetrievalResponse {

    String answer;
    List<SourceCitation> sources;
    String rewrittenQuery;
    String intent;
    String topic;
    int candidateCount;
    int finalChunkCount;
    long querryMs;
    long embedMs;
    long searchMs;
    long rerankMs;
    long generateMs;
    long totalMs;
}
