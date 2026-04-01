package com.rupesh.rag.evaluation.service;

import com.rupesh.rag.evaluation.model.EvaluationQuery;
import com.rupesh.rag.evaluation.model.EvaluationReport;
import com.rupesh.rag.evaluation.model.EvaluationResult;
import com.rupesh.rag.evaluation.model.QueryResponseEnvelope;
import java.util.List;
import java.util.Locale;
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

        double recallAtK = recallAtK(query.expectedChunkIds(), returnedChunkIds);
        double mrr = mrr(query.expectedChunkIds(), returnedChunkIds);
        double ndcg = ndcg(query.expectedChunkIds(), returnedChunkIds);
        double citationCorrectness = citationCorrectness(query, returnedChunkIds, returnedDocumentIds);
        double answerGroundedness = answerGroundedness(query.expectedTerms(), response.answer());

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
                answerGroundedness,
                latencyMs,
                returnedChunkIds,
                returnedDocumentIds);
    }

    public EvaluationReport summarize(List<EvaluationResult> results) {
        List<EvaluationResult> successful = results.stream().filter(EvaluationResult::success).toList();
        List<Long> latencies = successful.stream().map(EvaluationResult::latencyMs).sorted().toList();
        return new EvaluationReport(
                new EvaluationReport.Summary(
                        results.size(),
                        successful.size(),
                        average(successful.stream().map(EvaluationResult::recallAtK).toList()),
                        average(successful.stream().map(EvaluationResult::mrr).toList()),
                        average(successful.stream().map(EvaluationResult::ndcg).toList()),
                        average(successful.stream().map(EvaluationResult::citationCorrectness).toList()),
                        average(successful.stream().map(EvaluationResult::answerGroundedness).toList()),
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

    double citationCorrectness(EvaluationQuery query, List<String> returnedChunkIds, List<String> returnedDocumentIds) {
        List<String> expectedChunkIds = query.expectedChunkIds() == null ? List.of() : query.expectedChunkIds();
        List<String> expectedDocumentIds = query.expectedDocumentIds() == null ? List.of() : query.expectedDocumentIds();
        if (returnedChunkIds.isEmpty() && returnedDocumentIds.isEmpty()) {
            return 0.0d;
        }
        long chunkHits = returnedChunkIds.stream().filter(expectedChunkIds::contains).count();
        long documentHits = returnedDocumentIds.stream().filter(expectedDocumentIds::contains).count();
        double numerator = chunkHits + documentHits;
        double denominator = returnedChunkIds.size() + Math.max(1, returnedDocumentIds.size());
        return denominator == 0.0d ? 0.0d : numerator / denominator;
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
