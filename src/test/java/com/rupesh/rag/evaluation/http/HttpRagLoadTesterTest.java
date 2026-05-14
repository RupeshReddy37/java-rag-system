package com.rupesh.rag.evaluation.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.evaluation.model.LoadTestReport;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HttpRagLoadTesterTest {

    @TempDir
    Path tempDir;

    @Test
    void runProducesThroughputAndLatencySummaryForConcurrentQueries() throws Exception {
        Path dataset = tempDir.resolve("dataset.json");
        Files.writeString(dataset, """
                [
                  {
                    "id": "q-1",
                    "question": "What is retention?",
                    "expectedAnswer": "retention",
                    "expectedChunkIds": [],
                    "expectedDocumentIds": [],
                    "expectedTerms": ["retention"],
                    "tenantId": "tenant-a",
                    "documentId": "",
                    "accessTags": ["tenant-a"],
                    "topK": 5
                  },
                  {
                    "id": "q-2",
                    "question": "What is auth?",
                    "expectedAnswer": "auth",
                    "expectedChunkIds": [],
                    "expectedDocumentIds": [],
                    "expectedTerms": ["auth"],
                    "tenantId": "",
                    "documentId": "",
                    "accessTags": [],
                    "topK": 5
                  }
                ]
                """);

        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/api/query", this::handleQuery);
        server.start();
        try {
            EnterpriseRagProperties.LoadTest loadTest = new EnterpriseRagProperties.LoadTest();
            loadTest.setApiUrl("http://localhost:" + server.getAddress().getPort() + "/api/query");
            loadTest.setConcurrency(2);
            loadTest.setWarmupIterations(1);
            loadTest.setMeasuredIterations(4);
            loadTest.setRequestTimeoutSeconds(5);
            loadTest.setStreaming(false);
            loadTest.setEnforceThresholds(false);
            HttpRagLoadTester tester = new HttpRagLoadTester(loadTest);
            Path output = tempDir.resolve("load-report.json");

            LoadTestReport report = tester.run(dataset.toString(), loadTest.getApiUrl(), output, 2, 1, 4);

            assertThat(Files.exists(output)).isTrue();
            assertThat(report.summary().concurrency()).isEqualTo(2);
            assertThat(report.summary().warmupIterations()).isEqualTo(1);
            assertThat(report.summary().measuredIterations()).isEqualTo(4);
            assertThat(report.summary().totalRequests()).isEqualTo(4);
            assertThat(report.summary().successfulRequests()).isEqualTo(4);
            assertThat(report.summary().failedRequests()).isEqualTo(0);
            assertThat(report.summary().throughputRequestsPerSecond()).isGreaterThan(0.0d);
            assertThat(report.summary().p99LatencyMs()).isGreaterThanOrEqualTo(report.summary().p95LatencyMs());
            assertThat(report.summary().metadataFiltered().totalRequests()).isEqualTo(2);
            assertThat(report.summary().metadataFiltered().successfulRequests()).isEqualTo(2);
            assertThat(report.summary().metadataFiltered().failedRequests()).isEqualTo(0);
            assertThat(report.summary().metadataFiltered().p99LatencyMs())
                    .isGreaterThanOrEqualTo(report.summary().metadataFiltered().p95LatencyMs());
            assertThat(report.results()).hasSize(4);
            assertThat(report.results()).extracting("metadataFiltered").containsExactly(true, false, true, false);
        } finally {
            server.stop(0);
        }
    }

    private void handleQuery(HttpExchange exchange) {
        try {
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] response = """
                    {
                      "answer": "ok",
                      "citations": [],
                      "diagnostics": {"requestEcho": %s}
                    }
                    """.formatted(requestBody.contains("retention") ? "\"retention\"" : "\"auth\"")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(response);
            }
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
