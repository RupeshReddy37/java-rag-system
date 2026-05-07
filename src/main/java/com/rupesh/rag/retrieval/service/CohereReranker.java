package com.rupesh.rag.retrieval.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.ProviderCallExecutor;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import com.rupesh.rag.retrieval.spi.Reranker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class CohereReranker implements Reranker {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;
    private final ProviderCallExecutor providerCallExecutor;

    @Override
    public String providerId() {
        return "cohere";
    }

    @Override
    public List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int limit) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        return providerCallExecutor.execute(providerId(), true, () -> request(query, candidates, limit));
    }

    private List<RetrievedChunk> request(String query, List<RetrievedChunk> candidates, int limit) {
        EnterpriseRagProperties.Cohere cohere = properties.getModels().getCohere();
        List<RetrievedChunk> working = new ArrayList<>(candidates);
        List<String> documents = working.stream().map(this::documentText).toList();
        RerankResponse response = restClientBuilder.clone().baseUrl(cohere.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + required(cohere.getApiKey()))
                .build()
                .post()
                .uri("/v2/rerank")
                .body(Map.of(
                        "model", cohere.getRerankerModel(),
                        "query", query,
                        "documents", documents,
                        "top_n", Math.min(limit, documents.size())))
                .retrieve()
                .body(RerankResponse.class);
        if (response == null || response.results() == null || response.results().isEmpty()) {
            throw new IllegalStateException("Cohere reranker returned no results");
        }
        return response.results().stream()
                .filter(result -> result.index() >= 0 && result.index() < working.size())
                .sorted(Comparator.comparingDouble(RerankResult::relevanceScore).reversed())
                .limit(limit)
                .map(result -> {
                    RetrievedChunk chunk = working.get(result.index());
                    chunk.setRerankScore(result.relevanceScore());
                    return chunk;
                })
                .toList();
    }

    private String documentText(RetrievedChunk chunk) {
        return "Title: " + nullSafe(chunk.getDocumentTitle())
                + "\nSection: " + nullSafe(chunk.getSectionTitle())
                + "\nContent: " + truncate(nullSafe(chunk.getContent()), 4000);
    }

    private static String required(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("COHERE_API_KEY is required for the Cohere reranker");
        }
        return apiKey.trim();
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RerankResponse(List<RerankResult> results) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RerankResult(int index, @JsonProperty("relevance_score") double relevanceScore) {
    }
}
