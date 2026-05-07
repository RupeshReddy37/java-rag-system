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

    default List<RetrievedChunk> searchCorpus(
            String tenantId,
            List<UUID> documentVersionIds,
            String languageCode,
            String query,
            int limit,
            List<String> accessTags) {
        return documentVersionIds.stream()
                .flatMap(versionId -> search(tenantId, versionId, languageCode, query, limit, accessTags).stream())
                .sorted((left, right) -> Double.compare(right.getVectorScore(), left.getVectorScore()))
                .limit(limit)
                .toList();
    }
}
