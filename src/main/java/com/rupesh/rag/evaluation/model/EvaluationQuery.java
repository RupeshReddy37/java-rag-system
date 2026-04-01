package com.rupesh.rag.evaluation.model;

import java.util.List;

public record EvaluationQuery(
        String id,
        String question,
        String expectedAnswer,
        List<String> expectedChunkIds,
        List<String> expectedDocumentIds,
        List<String> expectedTerms,
        String tenantId,
        String documentId,
        List<String> accessTags,
        Integer topK) {
}
