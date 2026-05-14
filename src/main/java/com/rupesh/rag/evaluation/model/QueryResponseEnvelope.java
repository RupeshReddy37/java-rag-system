package com.rupesh.rag.evaluation.model;

import com.rupesh.rag.retrieval.model.SourceCitation;
import java.util.List;
import java.util.Map;

public record QueryResponseEnvelope(
        String answer,
        List<SourceCitation> citations,
        Map<String, Object> diagnostics) {

    public QueryResponseEnvelope(String answer, List<SourceCitation> citations) {
        this(answer, citations, Map.of());
    }
}
