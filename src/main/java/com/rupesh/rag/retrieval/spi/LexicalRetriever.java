package com.rupesh.rag.retrieval.spi;

import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.List;
import java.util.UUID;

public interface LexicalRetriever {

    List<RetrievedChunk> search(
            String tenantId,
            UUID documentVersionId,
            String languageCode,
            String query,
            int limit,
            List<String> accessTags);
}
