package com.rupesh.rag.platform.config;

import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "enterprise.rag")
public class EnterpriseRagProperties {

    private Security security = new Security();
    private Runtime runtime = new Runtime();
    private Qdrant qdrant = new Qdrant();
    private Storage storage = new Storage();
    private Ingestion ingestion = new Ingestion();
    private IngestionLoadTest ingestionLoadTest = new IngestionLoadTest();
    private Retrieval retrieval = new Retrieval();
    private Evaluation evaluation = new Evaluation();
    private LoadTest loadTest = new LoadTest();
    private Chunking chunking = new Chunking();
    private Ocr ocr = new Ocr();
    private Models models = new Models();
    private Features features = new Features();
    private Observability observability = new Observability();
    private Http http = new Http();
    private Resilience resilience = new Resilience();
    private Retention retention = new Retention();
    private Reconciliation reconciliation = new Reconciliation();
    private RateLimit rateLimit = new RateLimit();
    private Tenants tenants = new Tenants();

    @Getter
    @Setter
    public static class Security {
        private boolean enabled = true;
        private String defaultTenantId = "default-tenant";
        private String tenantClaim = "tenant_id";
        private String issuerUri;
        private String audience;
        private List<String> accessTagClaims = List.of("access_tags", "accessTags", "groups");
    }

    @Getter
    @Setter
    public static class Runtime {
        private RuntimeRole role = RuntimeRole.COMBINED;

        public boolean executesIngestion() {
            return role == RuntimeRole.COMBINED || role == RuntimeRole.WORKER;
        }
    }

    public enum RuntimeRole {
        COMBINED,
        API,
        WORKER
    }

    @Getter
    @Setter
    public static class Qdrant {
        private String host = "localhost";
        private int port = 6333;
        private int grpcPort = 6334;
        private String collectionName = "rag_chunks";
    }

    @Getter
    @Setter
    public static class Storage {
        private String provider = "local";
        private String basePath = "uploads/enterprise";
        private String artifactPath = "uploads/artifacts";
        private String s3Bucket;
        private String s3Region = "us-east-1";
        private String s3Endpoint;
        private String s3AccessKey;
        private String s3SecretKey;
        private String s3KeyPrefix = "documents";
        private boolean s3PathStyleAccess = false;
        private String s3ResolveCachePath = "uploads/cache";
        private String s3SseAlgorithm = "AES256";
        private String s3KmsKeyId;
    }

    @Getter
    @Setter
    public static class Reconciliation {
        private int batchSize = 100;
        private long intervalMs = 300_000L;
        private long initialDelayMs = 60_000L;
    }

    @Getter
    @Setter
    public static class Ingestion {
        private boolean asyncEnabled = true;
        private int pollIntervalMs = 5000;
        private int maxRetries = 3;
        private int batchSize = 32;
        private int dispatchBatchSize = 20;
        private int executorThreads = 2;
        private int executorQueueCapacity = 20;
        private int leaseDurationSeconds = 900;
        private String workerId = "worker-" + java.util.UUID.randomUUID();
        private int runningTimeoutSeconds = 900;
        private long maxFileBytes = 104_857_600L;
        private int maxPages = 500;
        private int maxExtractedCharacters = 5_000_000;
        private int maxCsvRows = 100_000;
        private int maxEmbeddedImages = 10_000;
        private long maxImagePixels = 250_000_000L;
        private long maxDecompressedBytes = 536_870_912L;
        private int extractionTimeoutSeconds = 120;
        private boolean antivirusEnabled = false;
        private String antivirusCommand = "clamscan";
        private int antivirusTimeoutSeconds = 120;
        private List<String> allowedMimeTypes = List.of(
                "application/pdf",
                "text/plain",
                "text/csv",
                "application/csv",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/msword");
    }

    @Getter
    @Setter
    public static class IngestionLoadTest {
        private String apiUrl = "http://localhost:8080/api/documents";
        private String jobStatusUrl = "http://localhost:8080/api/ingestion-jobs";
        private String outputPath = "target/rag-ingestion-load-test/results.json";
        private int concurrency = 4;
        private int warmupIterations = 2;
        private int measuredIterations = 20;
        private int payloadBytes = 4096;
        private int pollIntervalMs = 250;
        private int maxWaitSeconds = 120;
        private int connectTimeoutSeconds = 30;
        private String tenantId = "default-tenant";
        private String accessTags = "";
        private String sourceUriPrefix = "loadtest://documents/";
    }

    @Getter
    @Setter
    public static class Retrieval {
        private int denseTopK = 40;
        private int lexicalTopK = 40;
        private int finalTopK = 8;
        private int executorThreads = 8;
        private int executorQueueCapacity = 100;
        private int streamExecutorThreads = 8;
        private int streamExecutorQueueCapacity = 100;
        private int maxContextTokens = 6000;
        private int conversationMaxHistoryMessages = 12;
        private double rerankerBlendWeight = 0.75d;
        private boolean enableNeighborExpansion = true;
        private boolean enableQueryExpansion = true;
        private Map<String, String> queryExpansionSynonyms = Map.of(
                "jwt", "json web token",
                "api", "application programming interface",
                "db", "database",
                "auth", "authentication",
                "ui", "user interface",
                "ml", "machine learning",
                "ai", "artificial intelligence",
                "rag", "retrieval augmented generation");
    }

    @Getter
    @Setter
    public static class Evaluation {
        private int topK = 20;
        private int finalK = 10;
        private int minimumDatasetSize = 500;
        private String datasetResource = "rag-evaluation/query-test/test.json";
        private String apiUrl = "http://localhost:8080/api/v1/queries";
        private String outputPath = "target/rag-evaluation/results.json";
        private int connectTimeoutSeconds = 30;
        private int requestTimeoutSeconds = 120;
        private String bearerToken;
        private double minSuccessRate = 1.0d;
        private double minRecallAtK = 0.95d;
        private double minMrr = 0.85d;
        private double minNdcg = 0.85d;
        private double minCitationCorrectness = 0.90d;
        private double minCitationPrecision = 0.95d;
        private double minCitationRecall = 0.90d;
        private double minAnswerGroundedness = 0.99d;
        private double maxUnsupportedClaimRate = 0.01d;
        private double minAbstentionF1 = 0.90d;
        private double minHardQueryHybridLift = 0.03d;
        private double maxP95LatencyMs = 8_000d;
    }

    @Getter
    @Setter
    public static class LoadTest {
        private String datasetResource = "rag-evaluation/query-test/test.json";
        private String apiUrl = "http://localhost:8080/api/v1/queries:stream";
        private String outputPath = "target/rag-load-test/results.json";
        private int concurrency = 10;
        private int warmupIterations = 20;
        private int measuredIterations = 1_000;
        private int connectTimeoutSeconds = 30;
        private int requestTimeoutSeconds = 120;
        private boolean streaming = true;
        private boolean enforceThresholds = true;
        private String bearerToken;
        private double minThroughputRequestsPerSecond = 10.0d;
        private double maxRetrievalP95LatencyMs = 500.0d;
        private double maxRetrievalP99LatencyMs = 1_000.0d;
        private double maxP95TimeToFirstTokenMs = 1_500.0d;
        private double maxP95LatencyMs = 8_000.0d;
        private double maxErrorRate = 0.001d;
    }

    @Getter
    @Setter
    public static class Chunking {
        private int targetTokens = 500;
        private int minTokens = 250;
        private int maxTokens = 700;
        private int overlapTokens = 80;
    }

    @Getter
    @Setter
    public static class Ocr {
        private boolean enabled = true;
        private String provider = "noop";
        private double minTextDensityThreshold = 0.05d;
        private String command = "tesseract";
        private String language = "eng";
        private int renderDpi = 300;
        private int pageSegmentationMode = 1;
        private int timeoutSeconds = 60;
    }

    @Getter
    @Setter
    public static class Models {
        private String defaultEmbeddingProvider = "ollama";
        private String defaultChatProvider = "ollama";
        private String defaultRerankerProvider = "heuristic";
        private Ollama ollama = new Ollama();
        private SpringAi springAi = new SpringAi();
        private OpenAi openAi = new OpenAi();
        private Cohere cohere = new Cohere();
    }

    @Getter
    @Setter
    public static class Ollama {
        private String baseUrl = "http://localhost:11434";
        private String embeddingModel = "nomic-embed-text:latest";
        private String chatModel = "llama3.2:latest";
        private String rerankerModel = "llama3.2:latest";
    }

    @Getter
    @Setter
    public static class OpenAi {
        private String baseUrl = "https://api.openai.com";
        private String apiKey;
        private String embeddingModel = "text-embedding-3-large";
        private String chatModel = "gpt-5.6-sol";
    }

    @Getter
    @Setter
    public static class Cohere {
        private String baseUrl = "https://api.cohere.com";
        private String apiKey;
        private String rerankerModel = "rerank-v4.0-pro";
    }

    @Getter
    @Setter
    public static class SpringAi {
        private boolean enabled = false;
        private String chatProviderId = "spring-ai-ollama";
        private String embeddingProviderId = "spring-ai-ollama";
        private String modelChat = "none";
        private String modelEmbedding = "none";
        private Ollama ollama = new Ollama();
        private Init init = new Init();
    }

    @Getter
    @Setter
    public static class Init {
        private String pullModelStrategy = "never";
        private String timeout = "5m";
        private int maxRetries = 0;
    }

    @Getter
    @Setter
    public static class Features {
        private boolean storeConversationHistory = false;
        private boolean enableReranker = true;
        private boolean enableOcr = true;
        private boolean enableLegacyApis = false;
        private boolean enforceGroundedCitations = false;
    }

    @Getter
    @Setter
    public static class Tenants {
        private Limits defaultLimits = new Limits();
    }

    @Getter
    @Setter
    public static class Limits {
        private long maxDocuments = 10_000L;
        private long maxTotalBytes = 50L * 1024L * 1024L * 1024L;
        private int maxAccessTagsPerDocument = 32;
    }

    @Getter
    @Setter
    public static class Observability {
        private Logging logging = new Logging();
    }

    @Getter
    @Setter
    public static class Http {
        private int connectTimeoutSeconds = 5;
        private int readTimeoutSeconds = 90;
    }

    @Getter
    @Setter
    public static class Resilience {
        private int maxAttempts = 3;
        private long initialBackoffMs = 200;
        private long maxBackoffMs = 2_000;
        private int circuitFailureThreshold = 5;
        private int circuitOpenSeconds = 30;
        private int providerBulkheadMaxConcurrentCalls = 32;
        private long providerBulkheadAcquireTimeoutMs = 100;
    }

    @Getter
    @Setter
    public static class Retention {
        private long documentDeletionGraceSeconds = 604_800;
        private int purgeBatchSize = 20;
        private long purgeIntervalMs = 60_000;
        private long purgeLeaseSeconds = 900;
    }

    @Getter
    @Setter
    public static class RateLimit {
        private boolean enabled = true;
        private int queryRequestsPerMinute = 120;
        private int writeRequestsPerMinute = 30;
    }

    @Getter
    @Setter
    public static class Logging {
        private String requestIdHeader = "X-Request-Id";
        private String tenantHeader = "X-Tenant-Id";
        private boolean includeStacktrace = false;
    }
}
