package com.rupesh.rag.indexing.service;

import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class EmbeddingProviderRegistry {

    private final List<EmbeddingProvider> providers;
    private final EnterpriseRagProperties properties;

    public EmbeddingProviderRegistry(List<EmbeddingProvider> providers, EnterpriseRagProperties properties) {
        this.providers = providers;
        this.properties = properties;
    }

    public EmbeddingProvider defaultProvider() {
        return providers.stream()
                .filter(provider -> provider.providerId().equalsIgnoreCase(properties.getModels().getDefaultEmbeddingProvider()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No embedding provider configured for " + properties.getModels().getDefaultEmbeddingProvider()));
    }
}
