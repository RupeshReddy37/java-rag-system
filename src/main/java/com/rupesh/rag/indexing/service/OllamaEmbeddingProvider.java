package com.rupesh.rag.indexing.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class OllamaEmbeddingProvider implements EmbeddingProvider {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;

    @Override
    public String providerId() {
        return "ollama";
    }

    @Override
    public String modelId() {
        return properties.getModels().getOllama().getEmbeddingModel();
    }

    @Override
    public List<Float> embed(String text) {
        return embedBatch(List.of(text)).getFirst();
    }

    @Override
    public List<List<Float>> embedBatch(List<String> texts) {
        RestClient client = restClientBuilder.baseUrl(properties.getModels().getOllama().getBaseUrl()).build();
        List<List<Float>> embeddings = new ArrayList<>();
        int batchSize = Math.max(1, properties.getIngestion().getBatchSize());
        for (int start = 0; start < texts.size(); start += batchSize) {
            List<String> batch = texts.subList(start, Math.min(start + batchSize, texts.size()));
            EmbedResponse response = client.post()
                    .uri("/api/embed")
                    .body(new EmbedRequest(modelId(), batch.size() == 1 ? batch.getFirst() : batch))
                    .retrieve()
                    .body(EmbedResponse.class);
            if (response == null || response.embeddings() == null || response.embeddings().isEmpty()) {
                throw new IllegalStateException("Embedding provider returned no embeddings");
            }
            if (response.embeddings().size() != batch.size()) {
                throw new IllegalStateException(
                        "Embedding provider returned %d embeddings for batch size %d"
                                .formatted(response.embeddings().size(), batch.size()));
            }
            embeddings.addAll(response.embeddings());
        }
        return embeddings;
    }

    private record EmbedRequest(String model, Object input) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record EmbedResponse(List<List<Float>> embeddings) {
    }
}
