package com.rupesh.rag.evaluation.http;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.evaluation.model.EvaluationQuery;
import com.rupesh.rag.evaluation.model.EvaluationReport;
import com.rupesh.rag.evaluation.model.EvaluationResult;
import com.rupesh.rag.evaluation.model.QueryResponseEnvelope;
import com.rupesh.rag.evaluation.service.RetrievalEvaluationMetrics;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.retrieval.model.SourceCitation;
import java.io.IOException;
import java.io.InputStream;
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
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class HttpRagEvaluator {

    private final EnterpriseRagProperties.Evaluation evaluationProperties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;
    private final RetrievalEvaluationMetrics metrics = new RetrievalEvaluationMetrics();

    public HttpRagEvaluator() {
        this(loadEvaluationProperties());
    }

    public HttpRagEvaluator(EnterpriseRagProperties.Evaluation evaluationProperties) {
        this.evaluationProperties = evaluationProperties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, evaluationProperties.getConnectTimeoutSeconds())))
                .build();
    }

    public static void main(String[] args) {
        try {
            HttpRagEvaluator evaluator = new HttpRagEvaluator();
            String datasetResource = args.length > 0 ? args[0] : evaluator.evaluationProperties.getDatasetResource();
            String apiUrl = args.length > 1 ? args[1] : evaluator.evaluationProperties.getApiUrl();
            Path outputPath = args.length > 2 ? Path.of(args[2]) : Path.of(evaluator.evaluationProperties.getOutputPath());
            evaluator.run(datasetResource, apiUrl, outputPath);
        } catch (Exception ex) {
            log.error("Evaluation failed", ex);
            throw new IllegalStateException("Evaluation failed", ex);
        }
    }

    public EvaluationReport run(String datasetResource, String apiUrl, Path outputPath) throws Exception {
        List<EvaluationQuery> dataset = loadDataset(datasetResource);
        if (dataset.size() < evaluationProperties.getMinimumDatasetSize()) {
            throw new IllegalStateException("Evaluation dataset has " + dataset.size()
                    + " queries; production certification requires at least "
                    + evaluationProperties.getMinimumDatasetSize());
        }
        Files.createDirectories(outputPath.toAbsolutePath().normalize().getParent());

        List<EvaluationResult> results = new ArrayList<>();
        for (EvaluationQuery query : dataset) {
            results.add(evaluate(query, apiUrl));
        }

        EvaluationReport report = metrics.summarize(results);
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(outputPath.toFile(), report);
        assertThresholds(report);

        log.info("Evaluation completed: dataset={}, results={}, recall@k={}, mrr={}, ndcg={}, citationCorrectness={}",
                datasetResource,
                results.size(),
                report.summary().recallAtK(),
                report.summary().mrr(),
                report.summary().ndcg(),
                report.summary().citationCorrectness());
        log.info("Evaluation latency percentiles: p50={}ms, p95={}ms, p99={}ms",
                report.summary().p50LatencyMs(),
                report.summary().p95LatencyMs(),
                report.summary().p99LatencyMs());
        return report;
    }

    EvaluationResult evaluate(EvaluationQuery query, String apiUrl) {
        long startedAt = System.nanoTime();
        try {
            String requestBody = objectMapper.writeValueAsString(buildRequest(query));
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(Math.max(1, evaluationProperties.getRequestTimeoutSeconds())))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody));
            if (evaluationProperties.getBearerToken() != null && !evaluationProperties.getBearerToken().isBlank()) {
                requestBuilder.header("Authorization", "Bearer " + evaluationProperties.getBearerToken().trim());
            }
            HttpRequest request = requestBuilder.build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long latencyMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            if (response.statusCode() != 200) {
                return EvaluationResult.failed(query, "HTTP " + response.statusCode(), latencyMs);
            }

            QueryResponseEnvelope queryResponse = parseQueryResponse(response.body());
            return metrics.evaluate(query, queryResponse, latencyMs);
        } catch (Exception ex) {
            long latencyMs = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
            return EvaluationResult.failed(query, ex.getMessage(), latencyMs);
        }
    }

    List<EvaluationQuery> loadDataset(String datasetResource) throws IOException {
        try (InputStream inputStream = openDataset(datasetResource)) {
            return objectMapper.readValue(inputStream, new TypeReference<List<EvaluationQuery>>() {
            });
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
        } else if (evaluationProperties.getTopK() > 0) {
            body.put("topK", evaluationProperties.getTopK());
        }
        return body;
    }

    private QueryResponseEnvelope parseQueryResponse(String responseBody) throws IOException {
        Map<String, Object> raw = objectMapper.readValue(responseBody, new TypeReference<Map<String, Object>>() {
        });
        String answer = raw.get("answer") == null ? "" : raw.get("answer").toString();
        List<SourceCitation> citations = raw.get("citations") instanceof List<?> items
                ? items.stream()
                        .filter(Map.class::isInstance)
                        .map(Map.class::cast)
                        .map(this::toCitation)
                        .toList()
                : List.of();
        Map<String, Object> diagnostics = raw.get("diagnostics") instanceof Map<?, ?> values
                ? values.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                        entry -> entry.getKey().toString(), Map.Entry::getValue))
                : Map.of();
        return new QueryResponseEnvelope(answer, citations, diagnostics);
    }

    private SourceCitation toCitation(Map<?, ?> raw) {
        return SourceCitation.builder()
                .documentId(uuidValue(raw.get("documentId")))
                .chunkId(uuidValue(raw.get("chunkId")))
                .sectionTitle(stringValue(raw.get("sectionTitle")))
                .subsectionTitle(stringValue(raw.get("subsectionTitle")))
                .pageNumber(intValue(raw.get("pageNumber")))
                .fileName(stringValue(raw.get("fileName")))
                .contentPreview(stringValue(raw.get("contentPreview")))
                .build();
    }

    private UUID uuidValue(Object value) {
        if (value == null || value.toString().isBlank()) {
            return null;
        }
        return UUID.fromString(value.toString());
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private Integer intValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(value.toString());
    }

    private static EnterpriseRagProperties.Evaluation loadEvaluationProperties() {
        EnterpriseRagProperties.Evaluation evaluation = new EnterpriseRagProperties.Evaluation();
        evaluation.setTopK(intSetting("RAG_EVALUATION_TOP_K", "enterprise.rag.evaluation.top-k", "rag.evaluation.top-k", evaluation.getTopK()));
        evaluation.setFinalK(intSetting("RAG_EVALUATION_FINAL_K", "enterprise.rag.evaluation.final-k", "rag.evaluation.final-k", evaluation.getFinalK()));
        evaluation.setMinimumDatasetSize(intSetting(
                "RAG_EVALUATION_MINIMUM_DATASET_SIZE",
                "enterprise.rag.evaluation.minimum-dataset-size",
                "rag.evaluation.minimum-dataset-size",
                evaluation.getMinimumDatasetSize()));
        evaluation.setDatasetResource(stringSetting(
                "RAG_EVALUATION_DATASET_RESOURCE",
                "enterprise.rag.evaluation.dataset-resource",
                "rag.evaluation.dataset-resource",
                evaluation.getDatasetResource()));
        evaluation.setApiUrl(stringSetting(
                "RAG_EVALUATION_API_URL",
                "enterprise.rag.evaluation.api-url",
                "rag.evaluation.api-url",
                evaluation.getApiUrl()));
        evaluation.setOutputPath(stringSetting(
                "RAG_EVALUATION_OUTPUT_PATH",
                "enterprise.rag.evaluation.output-path",
                "rag.evaluation.output-path",
                evaluation.getOutputPath()));
        evaluation.setConnectTimeoutSeconds(intSetting(
                "RAG_EVALUATION_CONNECT_TIMEOUT_SECONDS",
                "enterprise.rag.evaluation.connect-timeout-seconds",
                "rag.evaluation.connect-timeout-seconds",
                evaluation.getConnectTimeoutSeconds()));
        evaluation.setRequestTimeoutSeconds(intSetting(
                "RAG_EVALUATION_REQUEST_TIMEOUT_SECONDS",
                "enterprise.rag.evaluation.request-timeout-seconds",
                "rag.evaluation.request-timeout-seconds",
                evaluation.getRequestTimeoutSeconds()));
        evaluation.setBearerToken(stringSetting(
                "RAG_EVALUATION_BEARER_TOKEN",
                "enterprise.rag.evaluation.bearer-token",
                "rag.evaluation.bearer-token",
                evaluation.getBearerToken()));
        evaluation.setMinSuccessRate(doubleSetting("RAG_EVALUATION_MIN_SUCCESS_RATE", "enterprise.rag.evaluation.min-success-rate", evaluation.getMinSuccessRate()));
        evaluation.setMinRecallAtK(doubleSetting("RAG_EVALUATION_MIN_RECALL_AT_K", "enterprise.rag.evaluation.min-recall-at-k", evaluation.getMinRecallAtK()));
        evaluation.setMinMrr(doubleSetting("RAG_EVALUATION_MIN_MRR", "enterprise.rag.evaluation.min-mrr", evaluation.getMinMrr()));
        evaluation.setMinNdcg(doubleSetting("RAG_EVALUATION_MIN_NDCG", "enterprise.rag.evaluation.min-ndcg", evaluation.getMinNdcg()));
        evaluation.setMinCitationCorrectness(doubleSetting("RAG_EVALUATION_MIN_CITATION_CORRECTNESS", "enterprise.rag.evaluation.min-citation-correctness", evaluation.getMinCitationCorrectness()));
        evaluation.setMinCitationPrecision(doubleSetting("RAG_EVALUATION_MIN_CITATION_PRECISION", "enterprise.rag.evaluation.min-citation-precision", evaluation.getMinCitationPrecision()));
        evaluation.setMinCitationRecall(doubleSetting("RAG_EVALUATION_MIN_CITATION_RECALL", "enterprise.rag.evaluation.min-citation-recall", evaluation.getMinCitationRecall()));
        evaluation.setMinAnswerGroundedness(doubleSetting("RAG_EVALUATION_MIN_ANSWER_GROUNDEDNESS", "enterprise.rag.evaluation.min-answer-groundedness", evaluation.getMinAnswerGroundedness()));
        evaluation.setMaxUnsupportedClaimRate(doubleSetting("RAG_EVALUATION_MAX_UNSUPPORTED_CLAIM_RATE", "enterprise.rag.evaluation.max-unsupported-claim-rate", evaluation.getMaxUnsupportedClaimRate()));
        evaluation.setMinAbstentionF1(doubleSetting("RAG_EVALUATION_MIN_ABSTENTION_F1", "enterprise.rag.evaluation.min-abstention-f1", evaluation.getMinAbstentionF1()));
        evaluation.setMinHardQueryHybridLift(doubleSetting("RAG_EVALUATION_MIN_HARD_QUERY_HYBRID_LIFT", "enterprise.rag.evaluation.min-hard-query-hybrid-lift", evaluation.getMinHardQueryHybridLift()));
        evaluation.setMaxP95LatencyMs(doubleSetting("RAG_EVALUATION_MAX_P95_LATENCY_MS", "enterprise.rag.evaluation.max-p95-latency-ms", evaluation.getMaxP95LatencyMs()));
        return evaluation;
    }

    void assertThresholds(EvaluationReport report) {
        EvaluationReport.Summary summary = report.summary();
        List<String> failures = new ArrayList<>();
        double successRate = summary.totalQueries() == 0
                ? 0.0d
                : (double) summary.successfulQueries() / summary.totalQueries();
        requireAtLeast(failures, "successRate", successRate, evaluationProperties.getMinSuccessRate());
        requireAtLeast(failures, "recallAtK", summary.recallAtK(), evaluationProperties.getMinRecallAtK());
        requireAtLeast(failures, "mrr", summary.mrr(), evaluationProperties.getMinMrr());
        requireAtLeast(failures, "ndcg", summary.ndcg(), evaluationProperties.getMinNdcg());
        requireAtLeast(failures, "citationCorrectness", summary.citationCorrectness(), evaluationProperties.getMinCitationCorrectness());
        requireAtLeast(failures, "citationPrecision", summary.citationPrecision(), evaluationProperties.getMinCitationPrecision());
        requireAtLeast(failures, "citationRecall", summary.citationRecall(), evaluationProperties.getMinCitationRecall());
        requireAtLeast(failures, "answerGroundedness", summary.answerGroundedness(), evaluationProperties.getMinAnswerGroundedness());
        requireAtLeast(failures, "abstentionF1", summary.abstentionF1(), evaluationProperties.getMinAbstentionF1());
        requireAtLeast(failures, "hardQueryHybridLift", summary.hardQueryHybridLift(), evaluationProperties.getMinHardQueryHybridLift());
        if (summary.unsupportedClaimRate() > evaluationProperties.getMaxUnsupportedClaimRate()) {
            failures.add("unsupportedClaimRate=" + summary.unsupportedClaimRate() + " exceeds "
                    + evaluationProperties.getMaxUnsupportedClaimRate());
        }
        if (summary.p95LatencyMs() > evaluationProperties.getMaxP95LatencyMs()) {
            failures.add("p95LatencyMs=" + summary.p95LatencyMs() + " exceeds " + evaluationProperties.getMaxP95LatencyMs());
        }
        if (!failures.isEmpty()) {
            throw new IllegalStateException("RAG evaluation gates failed: " + String.join("; ", failures));
        }
    }

    private static void requireAtLeast(List<String> failures, String metric, double actual, double minimum) {
        if (actual < minimum) {
            failures.add(metric + "=" + actual + " is below " + minimum);
        }
    }

    private static String stringSetting(String envName, String propertyName, String legacyPropertyName, String defaultValue) {
        for (String candidate : List.of(propertyName, legacyPropertyName)) {
            String systemValue = System.getProperty(candidate);
            if (systemValue != null && !systemValue.isBlank()) {
                return systemValue;
            }
        }
        String envValue = System.getenv(envName);
        if (envValue != null && !envValue.isBlank()) {
            return envValue;
        }
        return defaultValue;
    }

    private static int intSetting(String envName, String propertyName, String legacyPropertyName, int defaultValue) {
        String value = stringSetting(envName, propertyName, legacyPropertyName, Integer.toString(defaultValue));
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Invalid integer value for " + propertyName + ": " + value, ex);
        }
    }

    private static double doubleSetting(String envName, String propertyName, double defaultValue) {
        String value = stringSetting(envName, propertyName, propertyName, Double.toString(defaultValue));
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Invalid decimal value for " + propertyName + ": " + value, ex);
        }
    }

    private InputStream openDataset(String datasetResource) throws IOException {
        if (datasetResource == null || datasetResource.isBlank()) {
            throw new IOException("Dataset resource must not be blank");
        }
        String normalized = datasetResource.trim();
        if (normalized.startsWith("classpath:")) {
            return openClasspathDataset(normalized.substring("classpath:".length()));
        }

        Path candidatePath = Path.of(normalized);
        if (Files.exists(candidatePath)) {
            return Files.newInputStream(candidatePath);
        }

        InputStream classpathStream = Thread.currentThread().getContextClassLoader().getResourceAsStream(normalized);
        if (classpathStream != null) {
            return classpathStream;
        }
        throw new IOException("Dataset resource not found on filesystem or classpath: " + datasetResource);
    }

    private InputStream openClasspathDataset(String classpathResource) throws IOException {
        String normalized = classpathResource.startsWith("/") ? classpathResource.substring(1) : classpathResource;
        InputStream inputStream = Thread.currentThread().getContextClassLoader().getResourceAsStream(normalized);
        if (inputStream == null) {
            throw new IOException("Classpath dataset resource not found: " + classpathResource);
        }
        return inputStream;
    }
}
