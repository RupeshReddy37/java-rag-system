package com.rupesh.rag.evaluation.model;

public record LoadTestResult(
        String queryId,
        boolean metadataFiltered,
        boolean success,
        int statusCode,
        long retrievalLatencyMs,
        long timeToFirstTokenMs,
        long latencyMs,
        String failureReason) {

    public LoadTestResult(
            String queryId,
            boolean metadataFiltered,
            boolean success,
            int statusCode,
            long latencyMs,
            String failureReason) {
        this(queryId, metadataFiltered, success, statusCode, -1L, -1L, latencyMs, failureReason);
    }
}
