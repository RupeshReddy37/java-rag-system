package com.rupesh.rag.retrieval.util;

import com.rupesh.rag.retrieval.model.RetrievedChunk;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class RetrievedChunkOrder {

    private RetrievedChunkOrder() {
    }

    public static Comparator<RetrievedChunk> comparator() {
        return Comparator
                .comparing(RetrievedChunk::getDocumentId, Comparator.nullsLast(UUID::compareTo))
                .thenComparing(RetrievedChunk::getChunkIndex, Comparator.nullsLast(Integer::compareTo));
    }

    public static List<RetrievedChunk> sort(List<RetrievedChunk> chunks) {
        return chunks.stream().sorted(comparator()).toList();
    }
}
