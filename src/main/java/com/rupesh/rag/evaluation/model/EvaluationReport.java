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
            double citationPrecision,
            double citationRecall,
            double answerGroundedness,
            double unsupportedClaimRate,
            double abstentionPrecision,
            double abstentionRecall,
            double abstentionF1,
            double hardQueryHybridLift,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs) {

        public Summary(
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
            this(totalQueries, successfulQueries, recallAtK, mrr, ndcg, citationCorrectness,
                    citationCorrectness, recallAtK, answerGroundedness, 1.0d - answerGroundedness,
                    1.0d, 1.0d, 1.0d, 0.0d, p50LatencyMs, p95LatencyMs, p99LatencyMs);
        }
    }
}
