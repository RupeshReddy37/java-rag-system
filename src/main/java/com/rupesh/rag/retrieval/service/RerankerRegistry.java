package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.retrieval.spi.Reranker;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class RerankerRegistry {

    private final List<Reranker> rerankers;
    private final EnterpriseRagProperties properties;

    public RerankerRegistry(List<Reranker> rerankers, EnterpriseRagProperties properties) {
        this.rerankers = rerankers;
        this.properties = properties;
    }

    public Reranker defaultReranker() {
        if (!properties.getFeatures().isEnableReranker()) {
            return rerankers.stream()
                    .filter(reranker -> reranker.providerId().equalsIgnoreCase("heuristic"))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No heuristic reranker configured"));
        }
        return rerankers.stream()
                .filter(reranker -> reranker.providerId().equalsIgnoreCase(properties.getModels().getDefaultRerankerProvider()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No reranker configured for " + properties.getModels().getDefaultRerankerProvider()));
    }
}
