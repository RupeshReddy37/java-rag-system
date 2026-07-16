package com.rupesh.rag.retrieval.model;

import lombok.Builder;
import lombok.Value;

import java.util.UUID;

@Value
@Builder
public class UserQuery {

    String rawQuery;
    String rewrittenQuery;
    String processedQuery;
    String expandedQuery;
    UUID documentIdFilter;
    String sectionFilter;
    Integer candidateTopK;
    Integer finalTopK;
}
