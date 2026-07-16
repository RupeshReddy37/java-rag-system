package com.rupesh.rag.evaluation.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.evaluation.model.EvaluationQuery;
import com.rupesh.rag.evaluation.model.EvaluationReport;
import com.rupesh.rag.evaluation.model.EvaluationResult;
import com.rupesh.rag.evaluation.model.QueryResponseEnvelope;
import com.rupesh.rag.retrieval.model.SourceCitation;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RetrievalEvaluationMetricsTest {

    private final RetrievalEvaluationMetrics metrics = new RetrievalEvaluationMetrics();

    @Test
    void computesCoreRetrievalMetricsFromQueryResponse() {
        UUID documentId = UUID.randomUUID();
        UUID expectedChunk = UUID.randomUUID();
        UUID distractorChunk = UUID.randomUUID();

        EvaluationQuery query = new EvaluationQuery(
                "q-1",
                "What is the retention period?",
                "The retention period is seven years.",
                List.of(expectedChunk.toString()),
                List.of(documentId.toString()),
                List.of("retention", "seven", "years"),
                "tenant-a",
                documentId.toString(),
                List.of("tenant-a"),
                5);

        QueryResponseEnvelope response = new QueryResponseEnvelope(
                "The retention period is seven years according to policy.",
                List.of(
                        SourceCitation.builder()
                                .documentId(documentId)
                                .chunkId(distractorChunk)
                                .fileName("policy.pdf")
                                .contentPreview("wrong")
                                .build(),
                        SourceCitation.builder()
                                .documentId(documentId)
                                .chunkId(expectedChunk)
                                .fileName("policy.pdf")
                                .contentPreview("correct")
                                .build()));

        EvaluationResult result = metrics.evaluate(query, response, 120);

        assertThat(result.recallAtK()).isEqualTo(1.0d);
        assertThat(result.mrr()).isEqualTo(0.5d);
        assertThat(result.ndcg()).isBetween(0.6d, 1.0d);
        assertThat(result.citationCorrectness()).isEqualTo(2.0d / 3.0d);
        assertThat(result.answerGroundedness()).isEqualTo(1.0d);
        assertThat(result.success()).isTrue();
    }

    @Test
    void summarizesAggregateMetrics() {
        List<EvaluationResult> results = List.of(
                new EvaluationResult("1", "q1", "e1", "a1", true, null, 1.0d, 1.0d, 1.0d, 0.8d, 0.9d, 100, List.of("c1"), List.of("d1")),
                new EvaluationResult("2", "q2", "e2", "a2", true, null, 0.5d, 0.5d, 0.6d, 0.5d, 0.4d, 200, List.of("c2"), List.of("d2")));

        EvaluationReport report = metrics.summarize(results);

        assertThat(report.summary().totalQueries()).isEqualTo(2);
        assertThat(report.summary().successfulQueries()).isEqualTo(2);
        assertThat(report.summary().recallAtK()).isEqualTo(0.75d);
        assertThat(report.summary().mrr()).isEqualTo(0.75d);
        assertThat(report.summary().citationCorrectness()).isEqualTo(0.65d);
        assertThat(report.summary().p50LatencyMs()).isEqualTo(100.0d);
        assertThat(report.summary().p95LatencyMs()).isEqualTo(200.0d);
        assertThat(report.summary().p99LatencyMs()).isEqualTo(200.0d);
    }
}
