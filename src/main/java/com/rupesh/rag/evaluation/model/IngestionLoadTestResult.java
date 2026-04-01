package com.rupesh.rag.evaluation.model;

public record IngestionLoadTestResult(
        String requestId,
        boolean success,
        String finalStatus,
        long latencyMs,
        String failureReason) {
}
