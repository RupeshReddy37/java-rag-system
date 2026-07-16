package com.rupesh.rag.evaluation.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.evaluation.model.EvaluationQuery;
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
}
