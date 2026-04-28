package com.rupesh.rag.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProductionReadinessValidatorTest {

    @Test
    void rejectsUnsafeProductionDefaults() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();

        assertThat(ProductionReadinessValidator.validate(properties))
                .contains(
                        "security issuer-uri is required",
                        "security audience is required",
                        "storage provider must be s3",
                        "production embedding provider must not be ollama",
                        "production runtime role must be API or WORKER");
    }

    @Test
    void acceptsCompleteProductionConfiguration() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getSecurity().setIssuerUri("https://identity.example.com/realms/rag");
        properties.getSecurity().setAudience("rag-api");
        properties.getStorage().setProvider("s3");
        properties.getStorage().setS3Bucket("enterprise-rag");
        properties.getModels().setDefaultEmbeddingProvider("openai");
        properties.getModels().setDefaultChatProvider("openai");
        properties.getModels().setDefaultRerankerProvider("cohere");
        properties.getRuntime().setRole(EnterpriseRagProperties.RuntimeRole.API);
        properties.getIngestion().setAntivirusEnabled(true);
        properties.getModels().getOpenAi().setApiKey("openai-test-key");
        properties.getModels().getCohere().setApiKey("cohere-test-key");

        assertThat(ProductionReadinessValidator.validate(properties)).isEmpty();
    }
}
