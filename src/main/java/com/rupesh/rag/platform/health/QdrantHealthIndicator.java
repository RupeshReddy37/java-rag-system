package com.rupesh.rag.platform.health;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component("qdrant")
public class QdrantHealthIndicator implements HealthIndicator {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;

    public QdrantHealthIndicator(EnterpriseRagProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.restClientBuilder = restClientBuilder;
    }

    @Override
    public Health health() {
        EnterpriseRagProperties.Qdrant qdrant = properties.getQdrant();
        try {
            restClientBuilder.clone().baseUrl("http://" + qdrant.getHost() + ":" + qdrant.getPort())
                    .build()
                    .get()
                    .uri("/collections")
                    .retrieve()
                    .toBodilessEntity();
            return Health.up()
                    .withDetail("host", qdrant.getHost())
                    .withDetail("port", qdrant.getPort())
                    .build();
        } catch (Exception ex) {
            return Health.down(ex)
                    .withDetail("host", qdrant.getHost())
                    .withDetail("port", qdrant.getPort())
                    .build();
        }
    }
}
