package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.retrieval.model.RetrievedChunk;
import com.rupesh.rag.retrieval.model.UserQuery;

import java.util.List;

/**
 * Pluggable reranker; swap in a cross-encoder implementation later.
 */
public interface ChunkReranker {

    List<RetrievedChunk> rerank(UserQuery query, List<RetrievedChunk> candidates, int limit);
}
