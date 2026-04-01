package com.rupesh.rag.evaluation.model;

import java.util.List;

public record EvaluationReport(
        Summary summary,
        List<EvaluationResult> results) {

    public record Summary(
            int totalQueries,
            int successfulQueries,
            double recallAtK,
            double mrr,
            double ndcg,
            double citationCorrectness,
            double answerGroundedness,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs) {
    }
}
