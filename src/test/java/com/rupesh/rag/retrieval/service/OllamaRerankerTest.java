package com.rupesh.rag.retrieval.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class OllamaRerankerTest {

    @Test
    void rerankUsesProviderScoresAndBlendWeight() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getRetrieval().setRerankerBlendWeight(1.0d);
        OllamaReranker reranker = new OllamaReranker(properties, RestClient.builder(), new ObjectMapper()) {
            @Override
            protected Map<Integer, Double> requestScores(String query, List<RetrievedChunk> candidates) {
                return Map.of(0, 0.2d, 1, 0.95d);
            }
        };

        RetrievedChunk lower = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(UUID.randomUUID())
                .content("low relevance")
                .vectorScore(0.9d)
                .rerankScore(0.9d)
                .build();
        RetrievedChunk higher = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(UUID.randomUUID())
                .content("higher relevance")
                .vectorScore(0.3d)
                .rerankScore(0.3d)
                .build();

        List<RetrievedChunk> reranked = reranker.rerank("query", List.of(lower, higher), 2);

        assertThat(reranked).hasSize(2);
        assertThat(reranked.getFirst().getContent()).isEqualTo("higher relevance");
        assertThat(reranked.getFirst().getRerankScore()).isEqualTo(0.95d);
    }

    @Test
    void rerankerRegistryFallsBackToHeuristicWhenDisabled() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setEnableReranker(false);
        HeuristicReranker heuristic = new HeuristicReranker(properties);
        RerankerRegistry registry = new RerankerRegistry(List.of(heuristic), properties);

        assertThat(registry.defaultReranker()).isSameAs(heuristic);
    }

    @Test
    void rerankerRegistryRequiresConfiguredProviderWhenEnabled() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setEnableReranker(true);
        properties.getModels().setDefaultRerankerProvider("ollama");
        HeuristicReranker heuristic = new HeuristicReranker(properties);
        RerankerRegistry registry = new RerankerRegistry(List.of(heuristic), properties);

        assertThatThrownBy(registry::defaultReranker)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ollama");
    }

    @Test
    void heuristicRerankerStillScoresWhenFeatureFlagDisablesProviderReranking() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setEnableReranker(false);
        HeuristicReranker reranker = new HeuristicReranker(properties);

        RetrievedChunk weaker = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(UUID.randomUUID())
                .content("generic policy notes")
                .vectorScore(0.8d)
                .rerankScore(0.8d)
                .build();
        RetrievedChunk stronger = RetrievedChunk.builder()
                .chunkId(UUID.randomUUID())
                .documentId(UUID.randomUUID())
                .content("finance retention policy controls")
                .vectorScore(0.3d)
                .rerankScore(0.3d)
                .build();

        List<RetrievedChunk> reranked = reranker.rerank("finance retention policy", List.of(weaker, stronger), 2);

        assertThat(reranked.getFirst().getContent()).isEqualTo("finance retention policy controls");
        assertThat(reranked.getFirst().getRerankScore()).isGreaterThan(reranked.get(1).getRerankScore());
    }
}
