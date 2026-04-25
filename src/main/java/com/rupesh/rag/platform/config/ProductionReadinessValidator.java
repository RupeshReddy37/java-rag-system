package com.rupesh.rag.platform.config;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("prod")
public class ProductionReadinessValidator implements ApplicationRunner {

    private final EnterpriseRagProperties properties;

    public ProductionReadinessValidator(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> violations = validate(properties);
        if (!violations.isEmpty()) {
            throw new IllegalStateException("Invalid production configuration: " + String.join("; ", violations));
        }
    }

    static List<String> validate(EnterpriseRagProperties properties) {
        List<String> violations = new ArrayList<>();
        require(properties.getSecurity().isEnabled(), "security must be enabled", violations);
        requireText(properties.getSecurity().getIssuerUri(), "security issuer-uri is required", violations);
        requireText(properties.getSecurity().getAudience(), "security audience is required", violations);
        requireText(properties.getSecurity().getTenantClaim(), "security tenant-claim is required", violations);
        require("s3".equalsIgnoreCase(properties.getStorage().getProvider()), "storage provider must be s3", violations);
        requireText(properties.getStorage().getS3Bucket(), "storage s3-bucket is required", violations);
        require(List.of("AES256", "aws:kms").stream().anyMatch(
                        value -> value.equalsIgnoreCase(properties.getStorage().getS3SseAlgorithm())),
                "storage s3-sse-algorithm must be AES256 or aws:kms", violations);
        if ("aws:kms".equalsIgnoreCase(properties.getStorage().getS3SseAlgorithm())) {
            requireText(properties.getStorage().getS3KmsKeyId(), "storage s3-kms-key-id is required for aws:kms", violations);
        }
        if (properties.getStorage().getS3Endpoint() != null && !properties.getStorage().getS3Endpoint().isBlank()) {
            requireHttps(properties.getStorage().getS3Endpoint(), "storage s3-endpoint must use HTTPS", violations);
        }
        require(!"ollama".equalsIgnoreCase(properties.getModels().getDefaultEmbeddingProvider()),
                "production embedding provider must not be ollama", violations);
        require(!"ollama".equalsIgnoreCase(properties.getModels().getDefaultChatProvider()),
                "production chat provider must not be ollama", violations);
        require(!"heuristic".equalsIgnoreCase(properties.getModels().getDefaultRerankerProvider()),
                "production reranker provider must not be heuristic", violations);
        require(properties.getIngestion().isAntivirusEnabled(),
                "production antivirus scanning must be enabled", violations);
        requireText(properties.getIngestion().getAntivirusCommand(),
                "ingestion antivirus-command is required", violations);
        requireText(properties.getModels().getOpenAi().getApiKey(), "OpenAI API key is required", violations);
        requireText(properties.getModels().getCohere().getApiKey(), "Cohere API key is required", violations);
        requireText(properties.getQdrant().getCollectionName(), "Qdrant collection-name is required", violations);
        require(properties.getHttp().getConnectTimeoutSeconds() > 0,
                "HTTP connect timeout must be positive", violations);
        require(properties.getHttp().getReadTimeoutSeconds() > 0,
                "HTTP read timeout must be positive", violations);
        require(properties.getResilience().getMaxAttempts() >= 1
                        && properties.getResilience().getMaxAttempts() <= 5,
                "resilience max-attempts must be between 1 and 5", violations);
        require(properties.getResilience().getInitialBackoffMs() > 0
                        && properties.getResilience().getMaxBackoffMs() >= properties.getResilience().getInitialBackoffMs(),
                "resilience backoff bounds are invalid", violations);
        require(properties.getResilience().getCircuitFailureThreshold() > 0
                        && properties.getResilience().getCircuitOpenSeconds() > 0,
                "resilience circuit settings must be positive", violations);
        require(properties.getRetention().getDocumentDeletionGraceSeconds() >= 0,
                "document deletion grace must not be negative", violations);
        require(properties.getRetention().getPurgeBatchSize() >= 1
                        && properties.getRetention().getPurgeBatchSize() <= 100,
                "retention purge batch size must be between 1 and 100", violations);
        require(properties.getIngestion().getDispatchBatchSize() >= 1
                        && properties.getIngestion().getDispatchBatchSize() <= 100,
                "ingestion dispatch batch size must be between 1 and 100", violations);
        require(properties.getIngestion().getLeaseDurationSeconds() > 0,
                "ingestion lease duration must be positive", violations);
        require(properties.getIngestion().getBatchSize() > 0,
                "embedding batch size must be positive", violations);
        require(properties.getIngestion().getMaxFileBytes() > 0
                        && properties.getIngestion().getMaxPages() > 0
                        && properties.getIngestion().getMaxExtractedCharacters() > 0
                        && properties.getIngestion().getMaxCsvRows() > 0
                        && properties.getIngestion().getMaxEmbeddedImages() > 0
                        && properties.getIngestion().getMaxImagePixels() > 0
                        && properties.getIngestion().getMaxDecompressedBytes() > 0
                        && properties.getIngestion().getExtractionTimeoutSeconds() > 0,
                "ingestion resource bounds must be positive", violations);
        require(properties.getChunking().getMinTokens() > properties.getChunking().getOverlapTokens()
                        && properties.getChunking().getTargetTokens() >= properties.getChunking().getMinTokens()
                        && properties.getChunking().getMaxTokens() >= properties.getChunking().getTargetTokens(),
                "chunk token bounds are invalid", violations);
        require(properties.getTenants().getDefaultLimits().getMaxDocuments() > 0
                        && properties.getTenants().getDefaultLimits().getMaxTotalBytes() > 0,
                "tenant quotas must be positive", violations);
        require(properties.getRateLimit().isEnabled(),
                "tenant rate limiting must be enabled", violations);
        require(properties.getRateLimit().getQueryRequestsPerMinute() > 0
                        && properties.getRateLimit().getWriteRequestsPerMinute() > 0,
                "tenant rate limits must be positive", violations);
        require(properties.getRuntime().getRole() != EnterpriseRagProperties.RuntimeRole.COMBINED,
                "production runtime role must be API or WORKER", violations);
        if (properties.getRuntime().getRole() == EnterpriseRagProperties.RuntimeRole.WORKER) {
            requireText(properties.getIngestion().getWorkerId(), "ingestion worker-id is required", violations);
            require(!"worker-local".equals(properties.getIngestion().getWorkerId()),
                    "ingestion worker-id must uniquely identify each production worker", violations);
        }
        requireHttps(properties.getSecurity().getIssuerUri(), "security issuer-uri must use HTTPS", violations);
        return violations;
    }

    private static void requireText(String value, String message, List<String> violations) {
        require(value != null && !value.isBlank(), message, violations);
    }

    private static void requireHttps(String value, String message, List<String> violations) {
        if (value == null || value.isBlank()) {
            return;
        }
        try {
            require("https".equalsIgnoreCase(URI.create(value).getScheme()), message, violations);
        } catch (IllegalArgumentException ex) {
            violations.add(message);
        }
    }

    private static void require(boolean condition, String message, List<String> violations) {
        if (!condition) {
            violations.add(message);
        }
    }
}
