package com.rupesh.rag.evaluation.model;

import java.util.List;

public record EvaluationResult(
        String id,
        String question,
        String expectedAnswer,
        String actualAnswer,
        boolean success,
        String failureReason,
        double recallAtK,
        double mrr,
        double ndcg,
        double citationCorrectness,
        double answerGroundedness,
        long latencyMs,
        List<String> returnedChunkIds,
        List<String> returnedDocumentIds) {

    public static EvaluationResult failed(EvaluationQuery query, String failureReason, long latencyMs) {
        return new EvaluationResult(
                query.id(),
                query.question(),
                query.expectedAnswer(),
                "",
                false,
                failureReason,
                0.0d,
                0.0d,
                0.0d,
                0.0d,
                0.0d,
                latencyMs,
                List.of(),
                List.of());
    }
}
