package com.rupesh.rag.indexing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;

class SpringAiEmbeddingProviderTest {

    @Test
    void delegatesBatchEmbeddingToSpringAiModel() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getModels().getSpringAi().setEnabled(true);
        properties.getModels().getSpringAi().setEmbeddingProviderId("spring-ai-ollama");
        properties.getModels().getSpringAi().getOllama().setEmbeddingModel("nomic-embed-text:latest");
        SpringAiEmbeddingProvider provider = new SpringAiEmbeddingProvider(embeddingModel, properties);

        when(embeddingModel.embed(List.of("alpha", "beta"))).thenReturn(List.of(
                new float[]{0.1f, 0.2f},
                new float[]{0.3f, 0.4f}));

        assertThat(provider.providerId()).isEqualTo("spring-ai-ollama");
        assertThat(provider.modelId()).isEqualTo("nomic-embed-text:latest");
        assertThat(provider.embedBatch(List.of("alpha", "beta")))
                .containsExactly(List.of(0.1f, 0.2f), List.of(0.3f, 0.4f));
    }

    @Test
    void rejectsMismatchedEmbeddingBatchSizes() {
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getModels().getSpringAi().setEnabled(true);
        SpringAiEmbeddingProvider provider = new SpringAiEmbeddingProvider(embeddingModel, properties);

        when(embeddingModel.embed(List.of("alpha", "beta"))).thenReturn(List.of(new float[]{0.1f, 0.2f}));

        assertThatThrownBy(() -> provider.embedBatch(List.of("alpha", "beta")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("batch size");
    }
}
