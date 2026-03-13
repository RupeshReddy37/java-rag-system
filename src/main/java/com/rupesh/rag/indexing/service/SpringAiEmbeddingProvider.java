package com.rupesh.rag.indexing.service;

import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnClass(EmbeddingModel.class)
@ConditionalOnBean(EmbeddingModel.class)
@ConditionalOnProperty(prefix = "enterprise.rag.models.spring-ai", name = "enabled", havingValue = "true")
public class SpringAiEmbeddingProvider implements EmbeddingProvider {

    private final EmbeddingModel embeddingModel;
    private final EnterpriseRagProperties properties;

    @Override
    public String providerId() {
        return properties.getModels().getSpringAi().getEmbeddingProviderId();
    }

    @Override
    public String modelId() {
        return properties.getModels().getSpringAi().getOllama().getEmbeddingModel();
    }

    @Override
    public List<Float> embed(String text) {
        return toList(embeddingModel.embed(text));
    }

    @Override
    public List<List<Float>> embedBatch(List<String> texts) {
        List<float[]> embeddings = embeddingModel.embed(texts);
        if (embeddings == null || embeddings.isEmpty()) {
            throw new IllegalStateException("Spring AI embedding provider returned no embeddings");
        }
        if (embeddings.size() != texts.size()) {
            throw new IllegalStateException(
                    "Spring AI embedding provider returned %d embeddings for batch size %d"
                            .formatted(embeddings.size(), texts.size()));
        }
        return embeddings.stream().map(this::toList).toList();
    }

    private List<Float> toList(float[] embedding) {
        if (embedding == null || embedding.length == 0) {
            throw new IllegalStateException("Spring AI embedding provider returned an empty embedding vector");
        }
        List<Float> values = new java.util.ArrayList<>(embedding.length);
        for (float value : embedding) {
            values.add(value);
        }
        return List.copyOf(values);
    }
}
