package com.rupesh.rag.platform.health;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.Map;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.web.client.RestClient;

@Component("ollama")
@ConditionalOnExpression("""
        '${enterprise.rag.models.default-embedding-provider:ollama}'.equalsIgnoreCase('ollama')
        || '${enterprise.rag.models.default-chat-provider:ollama}'.equalsIgnoreCase('ollama')
        || '${enterprise.rag.models.default-reranker-provider:heuristic}'.equalsIgnoreCase('ollama')
        """)
public class OllamaHealthIndicator implements HealthIndicator {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;

    public OllamaHealthIndicator(EnterpriseRagProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.restClientBuilder = restClientBuilder;
    }

    @Override
    public Health health() {
        String baseUrl = properties.getModels().getOllama().getBaseUrl();
        try {
            Object response = restClientBuilder.clone().baseUrl(baseUrl)
                    .build()
                    .get()
                    .uri("/api/tags")
                    .retrieve()
                    .body(Object.class);
            return Health.up()
                    .withDetail("baseUrl", baseUrl)
                    .withDetail("embeddingModel", properties.getModels().getOllama().getEmbeddingModel())
                    .withDetail("chatModel", properties.getModels().getOllama().getChatModel())
                    .withDetail("rerankerModel", properties.getModels().getOllama().getRerankerModel())
                    .withDetail("tagsResponsePresent", response != null)
                    .build();
        } catch (Exception ex) {
            return Health.down(ex)
                    .withDetail("baseUrl", baseUrl)
                    .withDetail("embeddingModel", properties.getModels().getOllama().getEmbeddingModel())
                    .withDetail("chatModel", properties.getModels().getOllama().getChatModel())
                    .withDetail("rerankerModel", properties.getModels().getOllama().getRerankerModel())
                    .build();
        }
    }
}
