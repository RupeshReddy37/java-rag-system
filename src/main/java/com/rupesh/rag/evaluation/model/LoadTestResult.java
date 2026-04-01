package com.rupesh.rag.evaluation.model;

public record LoadTestResult(
        String queryId,
        boolean metadataFiltered,
        boolean success,
        int statusCode,
        long latencyMs,
        String failureReason) {
}
