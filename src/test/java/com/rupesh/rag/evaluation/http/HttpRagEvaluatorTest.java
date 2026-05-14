package com.rupesh.rag.evaluation.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rupesh.rag.evaluation.model.EvaluationQuery;
import com.rupesh.rag.evaluation.model.EvaluationReport;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

class HttpRagEvaluatorTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsDefaultDatasetFromMainResources() throws Exception {
        HttpRagEvaluator evaluator = new HttpRagEvaluator();

        List<EvaluationQuery> dataset = evaluator.loadDataset("rag-evaluation/query-test/test.json");

        assertThat(dataset).hasSize(3);
        assertThat(dataset.getFirst().id()).isEqualTo("rag-eval-1");
        assertThat(dataset.getFirst().tenantId()).isEqualTo("default-tenant");
        assertThat(dataset.get(2).expectedTerms())
                .contains("recall", "mrr", "ndcg", "citation", "groundedness", "latency");
    }

    @Test
    void loadsDatasetFromFilesystemPath() throws Exception {
        Path datasetFile = tempDir.resolve("dataset.json");
        Files.writeString(datasetFile, """
                [
                  {
                    "id": "file-backed-1",
                    "question": "What is recall?",
                    "expectedAnswer": "Recall measures how many relevant results are returned.",
                    "expectedChunkIds": [],
                    "expectedDocumentIds": [],
                    "expectedTerms": ["recall", "relevant", "results"],
                    "tenantId": "tenant-a",
                    "documentId": "",
                    "accessTags": ["tenant-a"],
                    "topK": 7
                  }
                ]
                """);
        HttpRagEvaluator evaluator = new HttpRagEvaluator();

        List<EvaluationQuery> dataset = evaluator.loadDataset(datasetFile.toString());

        assertThat(dataset).hasSize(1);
        assertThat(dataset.getFirst().id()).isEqualTo("file-backed-1");
        assertThat(dataset.getFirst().topK()).isEqualTo(7);
    }

    @Test
    void usesEvaluationDefaultsForTopKWhenQueryOmitsIt() {
        EnterpriseRagProperties.Evaluation evaluation = new EnterpriseRagProperties.Evaluation();
        evaluation.setTopK(9);
        HttpRagEvaluator evaluator = new HttpRagEvaluator(evaluation);

        EvaluationQuery query = new EvaluationQuery(
                "q-1",
                "What is recall?",
                "Recall measures how many relevant results are returned.",
                List.of(),
                List.of(),
                List.of("recall"),
                "default-tenant",
                null,
                List.of("default-tenant"),
                null);

        @SuppressWarnings("unchecked")
        Map<String, Object> request = (Map<String, Object>) ReflectionTestUtils.invokeMethod(evaluator, "buildRequest", query);

        assertThat(request).containsEntry("topK", 9);
        assertThat(request).containsEntry("tenantId", "default-tenant");
    }

    @Test
    void acceptsReportWhenEveryReleaseGatePasses() {
        HttpRagEvaluator evaluator = new HttpRagEvaluator(new EnterpriseRagProperties.Evaluation());
        EvaluationReport report = report(new EvaluationReport.Summary(
                500, 500, 0.96, 0.86, 0.86, 0.95, 0.96, 0.91, 0.995,
                0.005, 0.95, 0.95, 0.95, 0.04, 100, 4_000, 4_500));

        assertThatCode(() -> evaluator.assertThresholds(report)).doesNotThrowAnyException();
    }

    @Test
    void rejectsReportWithAllFailedReleaseGates() {
        HttpRagEvaluator evaluator = new HttpRagEvaluator(new EnterpriseRagProperties.Evaluation());
        EvaluationReport report = report(new EvaluationReport.Summary(
                500, 499, 0.70, 0.60, 0.65, 0.80, 0.80, 0.70, 0.75,
                0.25, 0.80, 0.80, 0.80, 0.01, 100, 8_001, 9_000));

        assertThatThrownBy(() -> evaluator.assertThresholds(report))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("successRate=0.998 is below 1.0")
                .hasMessageContaining("recallAtK=0.7 is below 0.95")
                .hasMessageContaining("mrr=0.6 is below 0.85")
                .hasMessageContaining("ndcg=0.65 is below 0.85")
                .hasMessageContaining("citationCorrectness=0.8 is below 0.9")
                .hasMessageContaining("citationPrecision=0.8 is below 0.95")
                .hasMessageContaining("citationRecall=0.7 is below 0.9")
                .hasMessageContaining("answerGroundedness=0.75 is below 0.99")
                .hasMessageContaining("unsupportedClaimRate=0.25 exceeds 0.01")
                .hasMessageContaining("abstentionF1=0.8 is below 0.9")
                .hasMessageContaining("hardQueryHybridLift=0.01 is below 0.03")
                .hasMessageContaining("p95LatencyMs=8001.0 exceeds 8000.0");
    }

    private EvaluationReport report(EvaluationReport.Summary summary) {
        return new EvaluationReport(summary, List.of());
    }
}
