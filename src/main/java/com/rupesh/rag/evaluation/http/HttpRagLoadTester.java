package com.rupesh.rag.evaluation.http;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.evaluation.model.EvaluationQuery;
import com.rupesh.rag.evaluation.model.LoadTestReport;
import com.rupesh.rag.evaluation.model.LoadTestResult;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class HttpRagLoadTester {

    private final EnterpriseRagProperties.LoadTest loadTestProperties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;
    private final HttpRagEvaluator evaluator = new HttpRagEvaluator();

    public HttpRagLoadTester() {
        this(loadLoadTestProperties());
    }

    public HttpRagLoadTester(EnterpriseRagProperties.LoadTest loadTestProperties) {
        this.loadTestProperties = loadTestProperties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, loadTestProperties.getConnectTimeoutSeconds())))
                .build();
    }

    public static void main(String[] args) {
        try {
            HttpRagLoadTester tester = new HttpRagLoadTester();
            EnterpriseRagProperties.LoadTest properties = tester.loadTestProperties;
            String datasetResource = args.length > 0 ? args[0] : properties.getDatasetResource();
            String apiUrl = args.length > 1 ? args[1] : properties.getApiUrl();
            Path outputPath = args.length > 2 ? Path.of(args[2]) : Path.of(properties.getOutputPath());
            tester.run(
                    datasetResource,
                    apiUrl,
                    outputPath,
                    properties.getConcurrency(),
                    properties.getWarmupIterations(),
                    properties.getMeasuredIterations());
        } catch (Exception ex) {
            log.error("Load test failed", ex);
            throw new IllegalStateException("Load test failed", ex);
        }
    }

    public LoadTestReport run(
            String datasetResource,
            String apiUrl,
            Path outputPath,
            int concurrency,
            int warmupIterations,
            int measuredIterations) throws Exception {

        List<EvaluationQuery> dataset = evaluator.loadDataset(datasetResource);
        if (dataset.isEmpty()) {
            throw new IllegalStateException("Load test dataset must not be empty");
        }
        Files.createDirectories(outputPath.toAbsolutePath().normalize().getParent());

        warmup(dataset, apiUrl, Math.max(0, warmupIterations));
        long startedAt = System.nanoTime();
        List<LoadTestResult> results = executeMeasured(dataset, apiUrl, Math.max(1, concurrency), Math.max(1, measuredIterations));
        long totalDurationMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();

        LoadTestReport report = new LoadTestReport(
                summarize(results, concurrency, warmupIterations, measuredIterations, totalDurationMs),
                results);
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(outputPath.toFile(), report);
        if (loadTestProperties.isEnforceThresholds()) {
            assertThresholds(report);
        }
        log.info(
                "Load test completed: dataset={}, concurrency={}, totalRequests={}, throughputRps={}, p95={}ms, p99={}ms",
                datasetResource,
                concurrency,
                report.summary().totalRequests(),
                report.summary().throughputRequestsPerSecond(),
                report.summary().p95LatencyMs(),
                report.summary().p99LatencyMs());
        return report;
    }

    LoadTestReport.Summary summarize(
            List<LoadTestResult> results,
            int concurrency,
            int warmupIterations,
            int measuredIterations,
            long totalDurationMs) {

        int successful = (int) results.stream().filter(LoadTestResult::success).count();
        int failed = results.size() - successful;
        List<Long> latencies = results.stream()
                .map(LoadTestResult::latencyMs)
                .sorted()
                .toList();
        List<Long> retrievalLatencies = availableMeasurements(results, LoadTestResult::retrievalLatencyMs);
        List<Long> firstTokenLatencies = availableMeasurements(results, LoadTestResult::timeToFirstTokenMs);
        double throughput = totalDurationMs <= 0
                ? results.size()
                : (results.size() * 1000.0d) / totalDurationMs;
        double errorRate = results.isEmpty() ? 1.0d : failed / (double) results.size();

        return new LoadTestReport.Summary(
                concurrency,
                warmupIterations,
                measuredIterations,
                results.size(),
                successful,
                failed,
                errorRate,
                throughput,
                percentile(retrievalLatencies, 0.95d),
                percentile(retrievalLatencies, 0.99d),
                percentile(firstTokenLatencies, 0.95d),
                percentile(latencies, 0.50d),
                percentile(latencies, 0.95d),
                percentile(latencies, 0.99d),
                totalDurationMs,
                metadataFilteredSummary(results));
    }

    private void warmup(List<EvaluationQuery> dataset, String apiUrl, int warmupIterations) throws Exception {
        for (int index = 0; index < warmupIterations; index++) {
            executeRequest(dataset.get(index % dataset.size()), apiUrl);
        }
    }

    private List<LoadTestResult> executeMeasured(
            List<EvaluationQuery> dataset,
            String apiUrl,
            int concurrency,
            int measuredIterations) throws Exception {

        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        try {
            List<Callable<LoadTestResult>> tasks = new ArrayList<>();
            for (int index = 0; index < measuredIterations; index++) {
                EvaluationQuery query = dataset.get(index % dataset.size());
                tasks.add(() -> executeRequest(query, apiUrl));
            }
            List<Future<LoadTestResult>> futures = executor.invokeAll(tasks);
            List<LoadTestResult> results = new ArrayList<>(futures.size());
            for (Future<LoadTestResult> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private LoadTestResult executeRequest(EvaluationQuery query, String apiUrl) {
        return loadTestProperties.isStreaming()
                ? executeStreamingRequest(query, apiUrl)
                : executeJsonRequest(query, apiUrl);
    }

    private LoadTestResult executeJsonRequest(EvaluationQuery query, String apiUrl) {
        long startedAt = System.nanoTime();
        boolean metadataFiltered = isMetadataFiltered(query);
        try {
            String requestBody = objectMapper.writeValueAsString(buildRequest(query));
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(Math.max(1, loadTestProperties.getRequestTimeoutSeconds())))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody));
            applyAuthorization(requestBuilder);
            HttpRequest request = requestBuilder.build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            if (response.statusCode() != 200) {
                return new LoadTestResult(query.id(), metadataFiltered, false, response.statusCode(), latencyMs, "HTTP " + response.statusCode());
            }
            Map<String, Object> body = objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {
            });
            long retrievalMs = retrievalLatency(body.get("diagnostics"));
            return new LoadTestResult(query.id(), metadataFiltered, true, response.statusCode(),
                    retrievalMs, -1L, latencyMs, null);
        } catch (Exception ex) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            return new LoadTestResult(query.id(), metadataFiltered, false, 0, latencyMs, ex.getMessage());
        }
    }

    private LoadTestResult executeStreamingRequest(EvaluationQuery query, String apiUrl) {
        long startedAt = System.nanoTime();
        boolean metadataFiltered = isMetadataFiltered(query);
        try {
            String requestBody = objectMapper.writeValueAsString(buildRequest(query));
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(Math.max(1, loadTestProperties.getRequestTimeoutSeconds())))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody));
            applyAuthorization(requestBuilder);
            HttpResponse<InputStream> response = httpClient.send(
                    requestBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                long latencyMs = elapsedMs(startedAt);
                response.body().close();
                return new LoadTestResult(query.id(), metadataFiltered, false, response.statusCode(),
                        -1L, -1L, latencyMs, "HTTP " + response.statusCode());
            }

            long ttftMs = -1L;
            long retrievalMs = -1L;
            String event = "";
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), java.nio.charset.StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("event:")) {
                        event = line.substring("event:".length()).trim();
                    } else if (line.startsWith("data:")) {
                        String data = line.substring("data:".length()).trim();
                        if ("answer".equals(event) && ttftMs < 0) {
                            ttftMs = elapsedMs(startedAt);
                        } else if ("summary".equals(event)) {
                            Map<String, Object> summary = objectMapper.readValue(data, new TypeReference<Map<String, Object>>() {
                            });
                            retrievalMs = retrievalLatency(summary.get("diagnostics"));
                        } else if ("error".equals(event)) {
                            return new LoadTestResult(query.id(), metadataFiltered, false, response.statusCode(),
                                    retrievalMs, ttftMs, elapsedMs(startedAt), "SSE error event");
                        }
                    }
                }
            }
            long latencyMs = elapsedMs(startedAt);
            if (ttftMs < 0) {
                return new LoadTestResult(query.id(), metadataFiltered, false, response.statusCode(),
                        retrievalMs, -1L, latencyMs, "SSE stream contained no answer event");
            }
            return new LoadTestResult(query.id(), metadataFiltered, true, response.statusCode(),
                    retrievalMs, ttftMs, latencyMs, null);
        } catch (Exception ex) {
            return new LoadTestResult(query.id(), metadataFiltered, false, 0,
                    -1L, -1L, elapsedMs(startedAt), ex.getMessage());
        }
    }

    private Map<String, Object> buildRequest(EvaluationQuery query) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", query.question());
        if (query.tenantId() != null && !query.tenantId().isBlank()) {
            body.put("tenantId", query.tenantId());
        }
        if (query.documentId() != null && !query.documentId().isBlank()) {
            body.put("documentId", query.documentId());
        }
        if (query.accessTags() != null && !query.accessTags().isEmpty()) {
            body.put("accessTags", query.accessTags());
        }
        if (query.topK() != null) {
            body.put("topK", query.topK());
        }
        return body;
    }

    private double percentile(List<Long> latencies, double percentile) {
        if (latencies.isEmpty()) {
            return -1.0d;
        }
        int rank = (int) Math.ceil(percentile * latencies.size());
        int index = Math.max(0, Math.min(latencies.size() - 1, rank - 1));
        return latencies.get(index);
    }

    private LoadTestReport.FilterSummary metadataFilteredSummary(List<LoadTestResult> results) {
        List<LoadTestResult> filtered = results.stream()
                .filter(LoadTestResult::metadataFiltered)
                .toList();
        int successful = (int) filtered.stream().filter(LoadTestResult::success).count();
        int failed = filtered.size() - successful;
        List<Long> latencies = filtered.stream().map(LoadTestResult::latencyMs).sorted().toList();
        return new LoadTestReport.FilterSummary(
                filtered.size(),
                successful,
                failed,
                percentile(latencies, 0.50d),
                percentile(latencies, 0.95d),
                percentile(latencies, 0.99d));
    }

    private boolean isMetadataFiltered(EvaluationQuery query) {
        return (query.tenantId() != null && !query.tenantId().isBlank())
                || (query.documentId() != null && !query.documentId().isBlank())
                || (query.accessTags() != null && !query.accessTags().isEmpty());
    }

    void assertThresholds(LoadTestReport report) {
        LoadTestReport.Summary summary = report.summary();
        List<String> failures = new ArrayList<>();
        requireAtLeast(failures, "throughputRequestsPerSecond", summary.throughputRequestsPerSecond(),
                loadTestProperties.getMinThroughputRequestsPerSecond());
        requireAvailableAtMost(failures, "retrievalP95LatencyMs", summary.retrievalP95LatencyMs(),
                loadTestProperties.getMaxRetrievalP95LatencyMs());
        requireAvailableAtMost(failures, "retrievalP99LatencyMs", summary.retrievalP99LatencyMs(),
                loadTestProperties.getMaxRetrievalP99LatencyMs());
        requireAvailableAtMost(failures, "p95TimeToFirstTokenMs", summary.p95TimeToFirstTokenMs(),
                loadTestProperties.getMaxP95TimeToFirstTokenMs());
        requireAvailableAtMost(failures, "p95LatencyMs", summary.p95LatencyMs(),
                loadTestProperties.getMaxP95LatencyMs());
        if (summary.errorRate() >= loadTestProperties.getMaxErrorRate()) {
            failures.add("errorRate=" + summary.errorRate() + " must be below " + loadTestProperties.getMaxErrorRate());
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException("RAG performance gates failed: " + String.join("; ", failures));
        }
    }

    private List<Long> availableMeasurements(
            List<LoadTestResult> results,
            java.util.function.ToLongFunction<LoadTestResult> extractor) {
        return results.stream().filter(LoadTestResult::success).mapToLong(extractor).filter(value -> value >= 0).boxed().sorted().toList();
    }

    private long retrievalLatency(Object diagnosticsValue) {
        if (!(diagnosticsValue instanceof Map<?, ?> diagnostics)) {
            return -1L;
        }
        long embed = longValue(diagnostics.get("embedMs"));
        long dense = longValue(diagnostics.get("denseSearchMs"));
        long lexical = longValue(diagnostics.get("lexicalSearchMs"));
        long rerank = longValue(diagnostics.get("rerankMs"));
        if (embed < 0 || dense < 0 || lexical < 0 || rerank < 0) {
            return -1L;
        }
        return embed + Math.max(dense, lexical) + rerank;
    }

    private long longValue(Object value) {
        return value instanceof Number number ? number.longValue() : -1L;
    }

    private long elapsedMs(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    private void applyAuthorization(HttpRequest.Builder requestBuilder) {
        if (loadTestProperties.getBearerToken() != null && !loadTestProperties.getBearerToken().isBlank()) {
            requestBuilder.header("Authorization", "Bearer " + loadTestProperties.getBearerToken().trim());
        }
    }

    private void requireAtLeast(List<String> failures, String metric, double actual, double minimum) {
        if (actual < minimum) {
            failures.add(metric + "=" + actual + " is below " + minimum);
        }
    }

    private void requireAvailableAtMost(List<String> failures, String metric, double actual, double maximum) {
        if (actual < 0) {
            failures.add(metric + " is unavailable; use an admin-scoped token and the SSE endpoint");
        } else if (actual > maximum) {
            failures.add(metric + "=" + actual + " exceeds " + maximum);
        }
    }

    private static EnterpriseRagProperties.LoadTest loadLoadTestProperties() {
        EnterpriseRagProperties.LoadTest loadTest = new EnterpriseRagProperties.LoadTest();
        loadTest.setDatasetResource(stringSetting(
                "RAG_LOAD_TEST_DATASET_RESOURCE",
                "enterprise.rag.load-test.dataset-resource",
                loadTest.getDatasetResource()));
        loadTest.setApiUrl(stringSetting(
                "RAG_LOAD_TEST_API_URL",
                "enterprise.rag.load-test.api-url",
                loadTest.getApiUrl()));
        loadTest.setOutputPath(stringSetting(
                "RAG_LOAD_TEST_OUTPUT_PATH",
                "enterprise.rag.load-test.output-path",
                loadTest.getOutputPath()));
        loadTest.setConcurrency(intSetting(
                "RAG_LOAD_TEST_CONCURRENCY",
                "enterprise.rag.load-test.concurrency",
                loadTest.getConcurrency()));
        loadTest.setWarmupIterations(intSetting(
                "RAG_LOAD_TEST_WARMUP_ITERATIONS",
                "enterprise.rag.load-test.warmup-iterations",
                loadTest.getWarmupIterations()));
        loadTest.setMeasuredIterations(intSetting(
                "RAG_LOAD_TEST_MEASURED_ITERATIONS",
                "enterprise.rag.load-test.measured-iterations",
                loadTest.getMeasuredIterations()));
        loadTest.setConnectTimeoutSeconds(intSetting(
                "RAG_LOAD_TEST_CONNECT_TIMEOUT_SECONDS",
                "enterprise.rag.load-test.connect-timeout-seconds",
                loadTest.getConnectTimeoutSeconds()));
        loadTest.setRequestTimeoutSeconds(intSetting(
                "RAG_LOAD_TEST_REQUEST_TIMEOUT_SECONDS",
                "enterprise.rag.load-test.request-timeout-seconds",
                loadTest.getRequestTimeoutSeconds()));
        loadTest.setStreaming(booleanSetting("RAG_LOAD_TEST_STREAMING", "enterprise.rag.load-test.streaming", loadTest.isStreaming()));
        loadTest.setEnforceThresholds(booleanSetting("RAG_LOAD_TEST_ENFORCE_THRESHOLDS", "enterprise.rag.load-test.enforce-thresholds", loadTest.isEnforceThresholds()));
        loadTest.setBearerToken(stringSetting("RAG_LOAD_TEST_BEARER_TOKEN", "enterprise.rag.load-test.bearer-token", loadTest.getBearerToken()));
        loadTest.setMinThroughputRequestsPerSecond(doubleSetting("RAG_LOAD_TEST_MIN_THROUGHPUT_RPS", "enterprise.rag.load-test.min-throughput-requests-per-second", loadTest.getMinThroughputRequestsPerSecond()));
        loadTest.setMaxRetrievalP95LatencyMs(doubleSetting("RAG_LOAD_TEST_MAX_RETRIEVAL_P95_MS", "enterprise.rag.load-test.max-retrieval-p95-latency-ms", loadTest.getMaxRetrievalP95LatencyMs()));
        loadTest.setMaxRetrievalP99LatencyMs(doubleSetting("RAG_LOAD_TEST_MAX_RETRIEVAL_P99_MS", "enterprise.rag.load-test.max-retrieval-p99-latency-ms", loadTest.getMaxRetrievalP99LatencyMs()));
        loadTest.setMaxP95TimeToFirstTokenMs(doubleSetting("RAG_LOAD_TEST_MAX_P95_TTFT_MS", "enterprise.rag.load-test.max-p95-time-to-first-token-ms", loadTest.getMaxP95TimeToFirstTokenMs()));
        loadTest.setMaxP95LatencyMs(doubleSetting("RAG_LOAD_TEST_MAX_P95_LATENCY_MS", "enterprise.rag.load-test.max-p95-latency-ms", loadTest.getMaxP95LatencyMs()));
        loadTest.setMaxErrorRate(doubleSetting("RAG_LOAD_TEST_MAX_ERROR_RATE", "enterprise.rag.load-test.max-error-rate", loadTest.getMaxErrorRate()));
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

    private static boolean booleanSetting(String envName, String propertyName, boolean defaultValue) {
        return Boolean.parseBoolean(stringSetting(envName, propertyName, Boolean.toString(defaultValue)));
    }

    private static double doubleSetting(String envName, String propertyName, double defaultValue) {
        String value = stringSetting(envName, propertyName, Double.toString(defaultValue));
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Invalid decimal value for " + propertyName + ": " + value, ex);
        }
    }
}
