package com.rupesh.rag.evaluation.service;

import com.rupesh.rag.evaluation.model.EvaluationQuery;
import com.rupesh.rag.evaluation.model.EvaluationReport;
import com.rupesh.rag.evaluation.model.EvaluationResult;
import com.rupesh.rag.evaluation.model.QueryResponseEnvelope;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class RetrievalEvaluationMetrics {

    public EvaluationResult evaluate(EvaluationQuery query, QueryResponseEnvelope response, long latencyMs) {
        List<String> returnedChunkIds = response.citations() == null
                ? List.of()
                : response.citations().stream()
                        .map(com.rupesh.rag.retrieval.model.SourceCitation::getChunkId)
                        .filter(java.util.Objects::nonNull)
                        .map(UUID::toString)
                        .toList();
        List<String> returnedDocumentIds = response.citations() == null
                ? List.of()
                : response.citations().stream()
                        .map(com.rupesh.rag.retrieval.model.SourceCitation::getDocumentId)
                        .filter(java.util.Objects::nonNull)
                        .map(UUID::toString)
                        .distinct()
                        .toList();

        List<String> denseChunkIds = diagnosticIds(response.diagnostics(), "denseCandidateChunkIds");
        List<String> lexicalChunkIds = diagnosticIds(response.diagnostics(), "lexicalCandidateChunkIds");
        List<String> hybridChunkIds = diagnosticIds(response.diagnostics(), "hybridCandidateChunkIds");
        if (hybridChunkIds.isEmpty()) {
            hybridChunkIds = returnedChunkIds;
        }

        double recallAtK = recallAtK(query.expectedChunkIds(), limit(hybridChunkIds, 20));
        double mrr = mrr(query.expectedChunkIds(), limit(hybridChunkIds, 10));
        double ndcg = ndcg(query.expectedChunkIds(), limit(hybridChunkIds, 10));
        double citationPrecision = citationPrecision(query, returnedChunkIds, returnedDocumentIds);
        double citationRecall = citationRecall(query, returnedChunkIds, returnedDocumentIds);
        double citationCorrectness = f1(citationPrecision, citationRecall);
        double answerGroundedness = answerGroundedness(query.expectedTerms(), response.answer());
        boolean expectedAbstention = Boolean.TRUE.equals(query.shouldAbstain());
        boolean actualAbstention = isAbstention(response.answer());
        double unsupportedClaimRate = expectedAbstention && actualAbstention
                ? 0.0d
                : 1.0d - answerGroundedness;
        double denseRecall = recallAtK(query.expectedChunkIds(), limit(denseChunkIds, 20));
        double lexicalRecall = recallAtK(query.expectedChunkIds(), limit(lexicalChunkIds, 20));
        double hybridLift = recallAtK - Math.max(denseRecall, lexicalRecall);

        return new EvaluationResult(
                query.id(),
                query.question(),
                query.expectedAnswer(),
                response.answer(),
                true,
                null,
                recallAtK,
                mrr,
                ndcg,
                citationCorrectness,
                citationPrecision,
                citationRecall,
                answerGroundedness,
                unsupportedClaimRate,
                expectedAbstention,
                actualAbstention,
                Boolean.TRUE.equals(query.hardQuery()),
                denseRecall,
                lexicalRecall,
                hybridLift,
                latencyMs,
                returnedChunkIds,
                returnedDocumentIds);
    }

    public EvaluationReport summarize(List<EvaluationResult> results) {
        List<EvaluationResult> successful = results.stream().filter(EvaluationResult::success).toList();
        List<Long> latencies = successful.stream().map(EvaluationResult::latencyMs).sorted().toList();
        long truePositiveAbstentions = successful.stream()
                .filter(result -> result.expectedAbstention() && result.actualAbstention())
                .count();
        long predictedAbstentions = successful.stream().filter(EvaluationResult::actualAbstention).count();
        long expectedAbstentions = successful.stream().filter(EvaluationResult::expectedAbstention).count();
        double abstentionPrecision = ratio(truePositiveAbstentions, predictedAbstentions);
        double abstentionRecall = ratio(truePositiveAbstentions, expectedAbstentions);
        return new EvaluationReport(
                new EvaluationReport.Summary(
                        results.size(),
                        successful.size(),
                        average(successful.stream().map(EvaluationResult::recallAtK).toList()),
                        average(successful.stream().map(EvaluationResult::mrr).toList()),
                        average(successful.stream().map(EvaluationResult::ndcg).toList()),
                        average(successful.stream().map(EvaluationResult::citationCorrectness).toList()),
                        average(successful.stream().map(EvaluationResult::citationPrecision).toList()),
                        average(successful.stream().map(EvaluationResult::citationRecall).toList()),
                        average(successful.stream().map(EvaluationResult::answerGroundedness).toList()),
                        average(successful.stream().map(EvaluationResult::unsupportedClaimRate).toList()),
                        abstentionPrecision,
                        abstentionRecall,
                        f1(abstentionPrecision, abstentionRecall),
                        average(successful.stream()
                                .filter(EvaluationResult::hardQuery)
                                .map(EvaluationResult::hybridLift)
                                .toList()),
                        percentile(latencies, 0.50d),
                        percentile(latencies, 0.95d),
                        percentile(latencies, 0.99d)),
                results);
    }

    double recallAtK(List<String> expectedChunkIds, List<String> returnedChunkIds) {
        if (expectedChunkIds == null || expectedChunkIds.isEmpty()) {
            return returnedChunkIds.isEmpty() ? 1.0d : 0.0d;
        }
        long hits = expectedChunkIds.stream().filter(returnedChunkIds::contains).count();
        return hits / (double) expectedChunkIds.size();
    }

    double mrr(List<String> expectedChunkIds, List<String> returnedChunkIds) {
        if (expectedChunkIds == null || expectedChunkIds.isEmpty()) {
            return 1.0d;
        }
        for (int index = 0; index < returnedChunkIds.size(); index++) {
            if (expectedChunkIds.contains(returnedChunkIds.get(index))) {
                return 1.0d / (index + 1);
            }
        }
        return 0.0d;
    }

    double ndcg(List<String> expectedChunkIds, List<String> returnedChunkIds) {
        if (expectedChunkIds == null || expectedChunkIds.isEmpty()) {
            return 1.0d;
        }
        double dcg = 0.0d;
        for (int index = 0; index < returnedChunkIds.size(); index++) {
            if (expectedChunkIds.contains(returnedChunkIds.get(index))) {
                dcg += 1.0d / log2(index + 2);
            }
        }
        double idcg = 0.0d;
        int idealCount = Math.min(expectedChunkIds.size(), returnedChunkIds.size());
        for (int index = 0; index < idealCount; index++) {
            idcg += 1.0d / log2(index + 2);
        }
        return idcg == 0.0d ? 0.0d : dcg / idcg;
    }

    double citationPrecision(EvaluationQuery query, List<String> returnedChunkIds, List<String> returnedDocumentIds) {
        List<String> expectedChunkIds = query.expectedChunkIds() == null ? List.of() : query.expectedChunkIds();
        List<String> expectedDocumentIds = query.expectedDocumentIds() == null ? List.of() : query.expectedDocumentIds();
        if (!expectedChunkIds.isEmpty()) {
            if (returnedChunkIds.isEmpty()) {
                return 0.0d;
            }
            long hits = returnedChunkIds.stream().filter(expectedChunkIds::contains).count();
            return hits / (double) returnedChunkIds.size();
        }
        if (!expectedDocumentIds.isEmpty()) {
            if (returnedDocumentIds.isEmpty()) {
                return 0.0d;
            }
            long hits = returnedDocumentIds.stream().filter(expectedDocumentIds::contains).count();
            return hits / (double) returnedDocumentIds.size();
        }
        return returnedChunkIds.isEmpty() && returnedDocumentIds.isEmpty() ? 1.0d : 0.0d;
    }

    double citationRecall(EvaluationQuery query, List<String> returnedChunkIds, List<String> returnedDocumentIds) {
        List<String> expectedChunkIds = query.expectedChunkIds() == null ? List.of() : query.expectedChunkIds();
        if (!expectedChunkIds.isEmpty()) {
            return recallAtK(expectedChunkIds, returnedChunkIds);
        }
        List<String> expectedDocumentIds = query.expectedDocumentIds() == null ? List.of() : query.expectedDocumentIds();
        if (!expectedDocumentIds.isEmpty()) {
            return recallAtK(expectedDocumentIds, returnedDocumentIds);
        }
        return returnedChunkIds.isEmpty() && returnedDocumentIds.isEmpty() ? 1.0d : 0.0d;
    }

    double answerGroundedness(List<String> expectedTerms, String answer) {
        if (expectedTerms == null || expectedTerms.isEmpty()) {
            return answer == null || answer.isBlank() ? 0.0d : 1.0d;
        }
        Set<String> answerTerms = tokenize(answer);
        long hits = expectedTerms.stream()
                .map(term -> term.toLowerCase(Locale.ROOT))
                .filter(answerTerms::contains)
                .count();
        return hits / (double) expectedTerms.size();
    }

    private double average(List<Double> values) {
        if (values.isEmpty()) {
            return 0.0d;
        }
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0d);
    }

    private List<String> diagnosticIds(Map<String, Object> diagnostics, String key) {
        if (diagnostics == null || !(diagnostics.get(key) instanceof List<?> values)) {
            return List.of();
        }
        return values.stream().filter(java.util.Objects::nonNull).map(Object::toString).toList();
    }

    private List<String> limit(List<String> values, int maximum) {
        return values.size() <= maximum ? values : values.subList(0, maximum);
    }

    private boolean isAbstention(String answer) {
        if (answer == null || answer.isBlank()) {
            return true;
        }
        String normalized = answer.toLowerCase(Locale.ROOT);
        return List.of("cannot answer", "can't answer", "insufficient context", "not enough information",
                        "do not have enough information", "don't know", "do not know")
                .stream()
                .anyMatch(normalized::contains);
    }

    private double ratio(long numerator, long denominator) {
        return denominator == 0 ? 1.0d : numerator / (double) denominator;
    }

    private double f1(double precision, double recall) {
        return precision + recall == 0.0d ? 0.0d : 2.0d * precision * recall / (precision + recall);
    }

    private double percentile(List<Long> latencies, double percentile) {
        if (latencies.isEmpty()) {
            return 0.0d;
        }
        int rank = (int) Math.ceil(percentile * latencies.size());
        int index = Math.max(0, Math.min(latencies.size() - 1, rank - 1));
        return latencies.get(index);
    }

    private double log2(int value) {
        return Math.log(value) / Math.log(2);
    }

    private Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        return List.of(text.toLowerCase(Locale.ROOT).split("\\W+")).stream()
                .filter(token -> token.length() > 1)
                .collect(Collectors.toSet());
    }
}
