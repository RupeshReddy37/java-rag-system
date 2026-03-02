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
    private Tenants tenants = new Tenants();

    @Getter
    @Setter
    public static class Security {
        private boolean enabled;
        private String defaultTenantId = "default-tenant";
        private String tenantClaim = "tenant_id";
        private List<String> accessTagClaims = List.of("access_tags", "accessTags", "groups");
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
    }

    @Getter
    @Setter
    public static class Ingestion {
        private boolean asyncEnabled = true;
        private int pollIntervalMs = 5000;
        private int maxRetries = 3;
        private int batchSize = 32;
        private int runningTimeoutSeconds = 900;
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
        private int topK = 5;
        private int finalK = 5;
        private String datasetResource = "rag-evaluation/query-test/test.json";
        private String apiUrl = "http://localhost:8080/api/query";
        private String outputPath = "target/rag-evaluation/results.json";
        private int connectTimeoutSeconds = 30;
        private int requestTimeoutSeconds = 120;
    }

    @Getter
    @Setter
    public static class LoadTest {
        private String datasetResource = "rag-evaluation/query-test/test.json";
        private String apiUrl = "http://localhost:8080/api/query";
        private String outputPath = "target/rag-load-test/results.json";
        private int concurrency = 8;
        private int warmupIterations = 5;
        private int measuredIterations = 50;
        private int connectTimeoutSeconds = 30;
        private int requestTimeoutSeconds = 120;
    }

    @Getter
    @Setter
    public static class Chunking {
        private int targetTokens = 600;
        private int minTokens = 300;
        private int maxTokens = 900;
        private int overlapTokens = 120;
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
    public static class Logging {
        private String requestIdHeader = "X-Request-Id";
        private String tenantHeader = "X-Tenant-Id";
        private boolean includeStacktrace = true;
    }
}
