package com.rupesh.rag.evaluation.model;

import java.util.List;

public record LoadTestReport(
        Summary summary,
        List<LoadTestResult> results) {

    public record Summary(
            int concurrency,
            int warmupIterations,
            int measuredIterations,
            int totalRequests,
            int successfulRequests,
            int failedRequests,
            double throughputRequestsPerSecond,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs,
            long totalDurationMs,
            FilterSummary metadataFiltered) {
    }

    public record FilterSummary(
            int totalRequests,
            int successfulRequests,
            int failedRequests,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs) {
    }
}
