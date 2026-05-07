package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.retrieval.model.SourceCitation;
import java.util.List;

public interface QueryStreamListener {

    QueryStreamListener NO_OP = new QueryStreamListener() {
    };

    default void onSources(List<SourceCitation> citations) {
    }

    default void onAnswerDelta(String delta) {
    }
}
