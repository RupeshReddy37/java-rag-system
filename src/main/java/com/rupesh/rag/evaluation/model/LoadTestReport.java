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
            double errorRate,
            double throughputRequestsPerSecond,
            double retrievalP95LatencyMs,
            double retrievalP99LatencyMs,
            double p95TimeToFirstTokenMs,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs,
            long totalDurationMs,
            FilterSummary metadataFiltered) {

        public Summary(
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
            this(concurrency, warmupIterations, measuredIterations, totalRequests, successfulRequests,
                    failedRequests, totalRequests == 0 ? 1.0d : failedRequests / (double) totalRequests,
                    throughputRequestsPerSecond, -1.0d, -1.0d, -1.0d, p50LatencyMs, p95LatencyMs,
                    p99LatencyMs, totalDurationMs, metadataFiltered);
        }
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
