package com.rupesh.rag.retrieval.spi;

import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.List;

public interface Reranker {

    String providerId();

    List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int limit);
}
