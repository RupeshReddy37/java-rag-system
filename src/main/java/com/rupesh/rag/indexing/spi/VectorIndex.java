package com.rupesh.rag.indexing.spi;

import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface VectorIndex {

    void ensureCollection(String alias, int dimensions);

    void upsert(String alias, List<VectorIndexRecord> records);

    List<RetrievedChunk> search(String alias, List<Float> vector, int limit, Map<String, Object> filters);

    void deleteDocumentVersion(String alias, UUID documentVersionId);

    long countDocumentVersion(String alias, UUID documentVersionId);

    record VectorIndexRecord(String id, List<Float> vector, Map<String, Object> payload) {
    }
}
