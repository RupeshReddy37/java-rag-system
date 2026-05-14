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
        double citationPrecision,
        double citationRecall,
        double answerGroundedness,
        double unsupportedClaimRate,
        boolean expectedAbstention,
        boolean actualAbstention,
        boolean hardQuery,
        double denseRecallAt20,
        double lexicalRecallAt20,
        double hybridLift,
        long latencyMs,
        List<String> returnedChunkIds,
        List<String> returnedDocumentIds) {

    public EvaluationResult(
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
        this(id, question, expectedAnswer, actualAnswer, success, failureReason, recallAtK, mrr, ndcg,
                citationCorrectness, citationCorrectness, recallAtK, answerGroundedness,
                1.0d - answerGroundedness, false, false, false, recallAtK, recallAtK, 0.0d,
                latencyMs, returnedChunkIds, returnedDocumentIds);
    }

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
                0.0d,
                0.0d,
                1.0d,
                Boolean.TRUE.equals(query.shouldAbstain()),
                false,
                Boolean.TRUE.equals(query.hardQuery()),
                0.0d,
                0.0d,
                0.0d,
                latencyMs,
                List.of(),
                List.of());
    }
}
