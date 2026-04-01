package com.rupesh.rag.evaluation.http;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.evaluation.model.IngestionLoadTestReport;
import com.rupesh.rag.evaluation.model.IngestionLoadTestResult;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class HttpRagIngestionLoadTester {

    private final EnterpriseRagProperties.IngestionLoadTest properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;

    public HttpRagIngestionLoadTester() {
        this(loadIngestionLoadTestProperties());
    }

    public HttpRagIngestionLoadTester(EnterpriseRagProperties.IngestionLoadTest properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, properties.getConnectTimeoutSeconds())))
                .build();
    }

    public static void main(String[] args) {
        try {
            HttpRagIngestionLoadTester tester = new HttpRagIngestionLoadTester();
            EnterpriseRagProperties.IngestionLoadTest properties = tester.properties;
            Path outputPath = args.length > 0 ? Path.of(args[0]) : Path.of(properties.getOutputPath());
            tester.run(outputPath, properties.getConcurrency(), properties.getWarmupIterations(), properties.getMeasuredIterations());
        } catch (Exception ex) {
            log.error("Ingestion load test failed", ex);
        }
    }

    public IngestionLoadTestReport run(
            Path outputPath,
            int concurrency,
            int warmupIterations,
            int measuredIterations) throws Exception {

        Files.createDirectories(outputPath.toAbsolutePath().normalize().getParent());
        warmup(Math.max(0, warmupIterations));
        long startedAt = System.nanoTime();
        List<IngestionLoadTestResult> results = executeMeasured(Math.max(1, concurrency), Math.max(1, measuredIterations));
        long totalDurationMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();

        IngestionLoadTestReport report = new IngestionLoadTestReport(
                summarize(results, concurrency, warmupIterations, measuredIterations, totalDurationMs),
                results);
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(outputPath.toFile(), report);
        log.info(
                "Ingestion load test completed: concurrency={}, totalRequests={}, throughputRps={}, p95={}ms, p99={}ms",
                concurrency,
                report.summary().totalRequests(),
                report.summary().throughputRequestsPerSecond(),
                report.summary().p95LatencyMs(),
                report.summary().p99LatencyMs());
        return report;
    }

    IngestionLoadTestReport.Summary summarize(
            List<IngestionLoadTestResult> results,
            int concurrency,
            int warmupIterations,
            int measuredIterations,
            long totalDurationMs) {

        int successful = (int) results.stream().filter(IngestionLoadTestResult::success).count();
        int failed = results.size() - successful;
        List<Long> latencies = results.stream().map(IngestionLoadTestResult::latencyMs).sorted().toList();
        double throughput = totalDurationMs <= 0
                ? results.size()
                : (results.size() * 1000.0d) / totalDurationMs;

        return new IngestionLoadTestReport.Summary(
                concurrency,
                warmupIterations,
                measuredIterations,
                properties.getPayloadBytes(),
                results.size(),
                successful,
                failed,
                throughput,
                percentile(latencies, 0.50d),
                percentile(latencies, 0.95d),
                percentile(latencies, 0.99d),
                totalDurationMs);
    }

    private void warmup(int warmupIterations) throws Exception {
        for (int index = 0; index < warmupIterations; index++) {
            executeRequest(index);
        }
    }

    private List<IngestionLoadTestResult> executeMeasured(int concurrency, int measuredIterations) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        try {
            List<Callable<IngestionLoadTestResult>> tasks = new ArrayList<>();
            for (int index = 0; index < measuredIterations; index++) {
                final int requestIndex = index;
                tasks.add(() -> executeRequest(requestIndex));
            }
            List<Future<IngestionLoadTestResult>> futures = executor.invokeAll(tasks);
            List<IngestionLoadTestResult> results = new ArrayList<>(futures.size());
            for (Future<IngestionLoadTestResult> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private IngestionLoadTestResult executeRequest(int requestIndex) {
        long startedAt = System.nanoTime();
        String requestId = "ingestion-load-" + requestIndex + "-" + UUID.randomUUID();
        try {
            HttpResponse<String> uploadResponse = httpClient.send(buildUploadRequest(requestId), HttpResponse.BodyHandlers.ofString());
            long afterUploadMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            if (uploadResponse.statusCode() != 202) {
                return new IngestionLoadTestResult(requestId, false, "HTTP_" + uploadResponse.statusCode(), afterUploadMs, "Upload failed");
            }

            Map<String, Object> response = objectMapper.readValue(uploadResponse.body(), new TypeReference<Map<String, Object>>() {
            });
            String jobId = response.get("ingestionJobId") == null ? null : response.get("ingestionJobId").toString();
            if (jobId == null || jobId.isBlank()) {
                return new IngestionLoadTestResult(requestId, false, "ACCEPTED_WITHOUT_JOB", afterUploadMs, "Missing ingestionJobId");
            }
            return pollJob(requestId, jobId, startedAt);
        } catch (Exception ex) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            return new IngestionLoadTestResult(requestId, false, "EXCEPTION", latencyMs, ex.getMessage());
        }
    }

    private IngestionLoadTestResult pollJob(String requestId, String jobId, long startedAt) throws Exception {
        long deadlineNanos = System.nanoTime() + Duration.ofSeconds(Math.max(1, properties.getMaxWaitSeconds())).toNanos();
        String finalStatus = "TIMEOUT";
        String failureReason = "Job polling timed out";

        while (System.nanoTime() < deadlineNanos) {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getJobStatusUrl() + "/" + jobId))
                    .timeout(Duration.ofSeconds(Math.max(1, properties.getConnectTimeoutSeconds())))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            if (response.statusCode() != 200) {
                return new IngestionLoadTestResult(requestId, false, "HTTP_" + response.statusCode(), latencyMs, "Job polling failed");
            }

            Map<String, Object> payload = objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {
            });
            finalStatus = payload.get("status") == null ? "UNKNOWN" : payload.get("status").toString();
            failureReason = payload.get("failureReason") == null ? null : payload.get("failureReason").toString();
            if ("COMPLETED".equalsIgnoreCase(finalStatus)) {
                return new IngestionLoadTestResult(requestId, true, finalStatus, latencyMs, null);
            }
            if ("FAILED".equalsIgnoreCase(finalStatus)) {
                return new IngestionLoadTestResult(requestId, false, finalStatus, latencyMs, failureReason);
            }
            Thread.sleep(Math.max(1, properties.getPollIntervalMs()));
        }

        long latencyMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
        return new IngestionLoadTestResult(requestId, false, finalStatus, latencyMs, failureReason);
    }

    private HttpRequest buildUploadRequest(String requestId) {
        String boundary = "----RagLoadBoundary" + UUID.randomUUID();
        String fileName = requestId + ".txt";
        String content = payloadContent(requestId, properties.getPayloadBytes());
        List<String> parts = new ArrayList<>();
        parts.add(part(boundary, "tenantId", properties.getTenantId()));
        if (properties.getSourceUriPrefix() != null && !properties.getSourceUriPrefix().isBlank()) {
            parts.add(part(boundary, "sourceUri", properties.getSourceUriPrefix() + fileName));
        }
        if (properties.getAccessTags() != null && !properties.getAccessTags().isBlank()) {
            parts.add(part(boundary, "accessTags", properties.getAccessTags()));
        }
        parts.add(filePart(boundary, "file", fileName, "text/plain", content));
        parts.add("--" + boundary + "--\r\n");
        byte[] body = String.join("", parts).getBytes(StandardCharsets.UTF_8);

        return HttpRequest.newBuilder()
                .uri(URI.create(properties.getApiUrl()))
                .timeout(Duration.ofSeconds(Math.max(1, properties.getMaxWaitSeconds())))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
    }

    private String payloadContent(String requestId, int targetBytes) {
        String seed = "Enterprise ingestion load test payload for " + requestId + ". ";
        StringBuilder builder = new StringBuilder(Math.max(targetBytes, seed.length()));
        while (builder.length() < Math.max(64, targetBytes)) {
            builder.append(seed);
        }
        return builder.substring(0, Math.max(64, targetBytes));
    }

    private String part(String boundary, String name, String value) {
        return "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + value + "\r\n";
    }

    private String filePart(String boundary, String fieldName, String fileName, String contentType, String content) {
        return "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + fileName + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n"
                + content + "\r\n";
    }

    private double percentile(List<Long> latencies, double percentile) {
        if (latencies.isEmpty()) {
            return 0.0d;
        }
        int rank = (int) Math.ceil(percentile * latencies.size());
        int index = Math.max(0, Math.min(latencies.size() - 1, rank - 1));
        return latencies.get(index);
    }

    private static EnterpriseRagProperties.IngestionLoadTest loadIngestionLoadTestProperties() {
        EnterpriseRagProperties.IngestionLoadTest loadTest = new EnterpriseRagProperties.IngestionLoadTest();
        loadTest.setApiUrl(stringSetting(
                "RAG_INGESTION_LOAD_TEST_API_URL",
                "enterprise.rag.ingestion-load-test.api-url",
                loadTest.getApiUrl()));
        loadTest.setJobStatusUrl(stringSetting(
                "RAG_INGESTION_LOAD_TEST_JOB_STATUS_URL",
                "enterprise.rag.ingestion-load-test.job-status-url",
                loadTest.getJobStatusUrl()));
        loadTest.setOutputPath(stringSetting(
                "RAG_INGESTION_LOAD_TEST_OUTPUT_PATH",
                "enterprise.rag.ingestion-load-test.output-path",
                loadTest.getOutputPath()));
        loadTest.setConcurrency(intSetting(
                "RAG_INGESTION_LOAD_TEST_CONCURRENCY",
                "enterprise.rag.ingestion-load-test.concurrency",
                loadTest.getConcurrency()));
        loadTest.setWarmupIterations(intSetting(
                "RAG_INGESTION_LOAD_TEST_WARMUP_ITERATIONS",
                "enterprise.rag.ingestion-load-test.warmup-iterations",
                loadTest.getWarmupIterations()));
        loadTest.setMeasuredIterations(intSetting(
                "RAG_INGESTION_LOAD_TEST_MEASURED_ITERATIONS",
                "enterprise.rag.ingestion-load-test.measured-iterations",
                loadTest.getMeasuredIterations()));
        loadTest.setPayloadBytes(intSetting(
                "RAG_INGESTION_LOAD_TEST_PAYLOAD_BYTES",
                "enterprise.rag.ingestion-load-test.payload-bytes",
                loadTest.getPayloadBytes()));
        loadTest.setPollIntervalMs(intSetting(
                "RAG_INGESTION_LOAD_TEST_POLL_INTERVAL_MS",
                "enterprise.rag.ingestion-load-test.poll-interval-ms",
                loadTest.getPollIntervalMs()));
        loadTest.setMaxWaitSeconds(intSetting(
                "RAG_INGESTION_LOAD_TEST_MAX_WAIT_SECONDS",
                "enterprise.rag.ingestion-load-test.max-wait-seconds",
                loadTest.getMaxWaitSeconds()));
        loadTest.setConnectTimeoutSeconds(intSetting(
                "RAG_INGESTION_LOAD_TEST_CONNECT_TIMEOUT_SECONDS",
                "enterprise.rag.ingestion-load-test.connect-timeout-seconds",
                loadTest.getConnectTimeoutSeconds()));
        loadTest.setTenantId(stringSetting(
                "RAG_INGESTION_LOAD_TEST_TENANT_ID",
                "enterprise.rag.ingestion-load-test.tenant-id",
                loadTest.getTenantId()));
        loadTest.setAccessTags(stringSetting(
                "RAG_INGESTION_LOAD_TEST_ACCESS_TAGS",
                "enterprise.rag.ingestion-load-test.access-tags",
                loadTest.getAccessTags()));
        loadTest.setSourceUriPrefix(stringSetting(
                "RAG_INGESTION_LOAD_TEST_SOURCE_URI_PREFIX",
                "enterprise.rag.ingestion-load-test.source-uri-prefix",
                loadTest.getSourceUriPrefix()));
        return loadTest;
    }

    private static String stringSetting(String envName, String propertyName, String defaultValue) {
        String systemValue = System.getProperty(propertyName);
        if (systemValue != null && !systemValue.isBlank()) {
            return systemValue;
        }
        String envValue = System.getenv(envName);
        if (envValue != null && !envValue.isBlank()) {
            return envValue;
        }
        return defaultValue;
    }

    private static int intSetting(String envName, String propertyName, int defaultValue) {
        String value = stringSetting(envName, propertyName, Integer.toString(defaultValue));
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Invalid integer value for " + propertyName + ": " + value, ex);
        }
    }
}
