package com.rupesh.rag.evaluation.model;

import com.rupesh.rag.retrieval.model.SourceCitation;
import java.util.List;

public record QueryResponseEnvelope(
        String answer,
        List<SourceCitation> citations) {
}
