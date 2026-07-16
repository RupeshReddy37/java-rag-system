package com.rupesh.rag.evaluation.http;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.evaluation.model.IngestionLoadTestReport;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HttpRagIngestionLoadTesterTest {

    @TempDir
    Path tempDir;

    @Test
    void runMeasuresUploadAndJobCompletionLatency() throws Exception {
        Map<String, AtomicInteger> pollsByJobId = new ConcurrentHashMap<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/api/documents", exchange -> handleUpload(exchange, pollsByJobId));
        server.createContext("/api/ingestion-jobs", exchange -> handleJob(exchange, pollsByJobId));
        server.start();
        try {
            String baseUrl = "http://localhost:" + server.getAddress().getPort();
            EnterpriseRagProperties.IngestionLoadTest properties = new EnterpriseRagProperties.IngestionLoadTest();
            properties.setApiUrl(baseUrl + "/api/documents");
            properties.setJobStatusUrl(baseUrl + "/api/ingestion-jobs");
            properties.setConcurrency(2);
            properties.setWarmupIterations(1);
            properties.setMeasuredIterations(4);
            properties.setPayloadBytes(256);
            properties.setPollIntervalMs(5);
            properties.setMaxWaitSeconds(5);
            HttpRagIngestionLoadTester tester = new HttpRagIngestionLoadTester(properties);
            Path output = tempDir.resolve("ingestion-load-report.json");

            IngestionLoadTestReport report = tester.run(output, 2, 1, 4);

            assertThat(Files.exists(output)).isTrue();
            assertThat(report.summary().concurrency()).isEqualTo(2);
            assertThat(report.summary().warmupIterations()).isEqualTo(1);
            assertThat(report.summary().measuredIterations()).isEqualTo(4);
            assertThat(report.summary().payloadBytes()).isEqualTo(256);
            assertThat(report.summary().totalRequests()).isEqualTo(4);
            assertThat(report.summary().successfulRequests()).isEqualTo(4);
            assertThat(report.summary().failedRequests()).isEqualTo(0);
            assertThat(report.summary().throughputRequestsPerSecond()).isGreaterThan(0.0d);
            assertThat(report.summary().p99LatencyMs()).isGreaterThanOrEqualTo(report.summary().p95LatencyMs());
            assertThat(report.results()).hasSize(4);
            assertThat(report.results()).allSatisfy(result -> {
                assertThat(result.success()).isTrue();
                assertThat(result.finalStatus()).isEqualTo("COMPLETED");
            });
        } finally {
            server.stop(0);
        }
    }

    private void handleUpload(HttpExchange exchange, Map<String, AtomicInteger> pollsByJobId) {
        try {
            exchange.getRequestBody().readAllBytes();
            String jobId = UUID.randomUUID().toString();
            pollsByJobId.put(jobId, new AtomicInteger());
            byte[] response = """
                    {
                      "documentId": "%s",
                      "versionId": "%s",
                      "ingestionJobId": "%s",
                      "status": "ACCEPTED"
                    }
                    """.formatted(UUID.randomUUID(), UUID.randomUUID(), jobId)
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(202, response.length);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(response);
            }
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private void handleJob(HttpExchange exchange, Map<String, AtomicInteger> pollsByJobId) {
        try {
            String path = exchange.getRequestURI().getPath();
            String jobId = path.substring(path.lastIndexOf('/') + 1);
            int pollCount = pollsByJobId.computeIfAbsent(jobId, ignored -> new AtomicInteger()).incrementAndGet();
            String status = pollCount >= 2 ? "COMPLETED" : "RUNNING";
            byte[] response = """
                    {
                      "jobId": "%s",
                      "documentId": "%s",
                      "documentVersionId": "%s",
                      "status": "%s",
                      "attemptCount": 1,
                      "progressPercent": %d,
                      "failureReason": null,
                      "nextAttemptAt": null,
                      "stages": []
                    }
                    """.formatted(jobId, UUID.randomUUID(), UUID.randomUUID(), status, "COMPLETED".equals(status) ? 100 : 60)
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
