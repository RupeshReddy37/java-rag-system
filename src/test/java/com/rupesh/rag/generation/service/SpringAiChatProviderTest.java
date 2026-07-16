package com.rupesh.rag.generation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

class SpringAiChatProviderTest {

    @Test
    void delegatesToSpringAiChatModel() {
        ChatModel chatModel = mock(ChatModel.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getModels().getSpringAi().setEnabled(true);
        properties.getModels().getSpringAi().setChatProviderId("spring-ai-ollama");
        SpringAiChatProvider provider = new SpringAiChatProvider(chatModel, properties);

        when(chatModel.call("answer this")).thenReturn("  grounded answer  ");

        assertThat(provider.providerId()).isEqualTo("spring-ai-ollama");
        assertThat(provider.generate("answer this")).isEqualTo("grounded answer");
    }

    @Test
    void rejectsEmptySpringAiChatResponses() {
        ChatModel chatModel = mock(ChatModel.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getModels().getSpringAi().setEnabled(true);
        SpringAiChatProvider provider = new SpringAiChatProvider(chatModel, properties);

        when(chatModel.call("answer this")).thenReturn(" ");

        assertThatThrownBy(() -> provider.generate("answer this"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("empty response");
    }
}
