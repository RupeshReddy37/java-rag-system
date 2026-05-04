package com.rupesh.rag.indexing.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.ProviderCallExecutor;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class OpenAiEmbeddingProvider implements EmbeddingProvider {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;
    private final ProviderCallExecutor providerCallExecutor;

    @Override
    public String providerId() {
        return "openai";
    }

    @Override
    public String modelId() {
        return properties.getModels().getOpenAi().getEmbeddingModel();
    }

    @Override
    public List<Float> embed(String text) {
        return embedBatch(List.of(text)).getFirst();
    }

    @Override
    public List<List<Float>> embedBatch(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        return providerCallExecutor.execute(providerId(), true, () -> requestBatch(texts));
    }

    private List<List<Float>> requestBatch(List<String> texts) {
        EmbeddingResponse response = client().post()
                .uri("/v1/embeddings")
                .body(Map.of("model", modelId(), "input", texts, "encoding_format", "float"))
                .retrieve()
                .body(EmbeddingResponse.class);
        if (response == null || response.data() == null || response.data().size() != texts.size()) {
            throw new IllegalStateException("OpenAI returned an invalid embedding batch");
        }
        return response.data().stream()
                .sorted(Comparator.comparingInt(EmbeddingData::index))
                .map(EmbeddingData::embedding)
                .toList();
    }

    private RestClient client() {
        EnterpriseRagProperties.OpenAi openAi = properties.getModels().getOpenAi();
        return restClientBuilder.clone().baseUrl(openAi.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + required(openAi.getApiKey()))
                .build();
    }

    private static String required(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("OPENAI_API_KEY is required for the OpenAI embedding provider");
        }
        return apiKey.trim();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record EmbeddingResponse(List<EmbeddingData> data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record EmbeddingData(int index, List<Float> embedding) {
    }
}
