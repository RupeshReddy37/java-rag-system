package com.rupesh.rag.generation.service;

import com.rupesh.rag.generation.spi.ChatProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ChatProviderRegistry {

    private final List<ChatProvider> providers;
    private final EnterpriseRagProperties properties;

    public ChatProviderRegistry(List<ChatProvider> providers, EnterpriseRagProperties properties) {
        this.providers = providers;
        this.properties = properties;
    }

    public ChatProvider defaultProvider() {
        return providers.stream()
                .filter(provider -> provider.providerId().equalsIgnoreCase(properties.getModels().getDefaultChatProvider()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No chat provider configured for " + properties.getModels().getDefaultChatProvider()));
    }
}
