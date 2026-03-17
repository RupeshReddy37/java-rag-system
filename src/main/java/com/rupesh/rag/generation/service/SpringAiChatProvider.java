package com.rupesh.rag.generation.service;

import com.rupesh.rag.generation.spi.ChatProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnClass(ChatModel.class)
@ConditionalOnBean(ChatModel.class)
@ConditionalOnProperty(prefix = "enterprise.rag.models.spring-ai", name = "enabled", havingValue = "true")
public class SpringAiChatProvider implements ChatProvider {

    private final ChatModel chatModel;
    private final EnterpriseRagProperties properties;

    @Override
    public String providerId() {
        return properties.getModels().getSpringAi().getChatProviderId();
    }

    @Override
    public String generate(String prompt) {
        String response = chatModel.call(prompt);
        if (response == null || response.isBlank()) {
            throw new IllegalStateException("Spring AI chat provider returned empty response");
        }
        return response.trim();
    }
}
