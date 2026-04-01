package com.rupesh.rag.evaluation.model;

import java.util.List;

public record IngestionLoadTestReport(
        Summary summary,
        List<IngestionLoadTestResult> results) {

    public record Summary(
            int concurrency,
            int warmupIterations,
            int measuredIterations,
            int payloadBytes,
            int totalRequests,
            int successfulRequests,
            int failedRequests,
            double throughputRequestsPerSecond,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs,
            long totalDurationMs) {
    }
}
