package com.rupesh.rag.generation.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.rupesh.rag.generation.spi.ChatProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class OllamaChatProvider implements ChatProvider {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;

    @Override
    public String providerId() {
        return "ollama";
    }

    @Override
    public String generate(String prompt) {
        RestClient client = restClientBuilder.baseUrl(properties.getModels().getOllama().getBaseUrl()).build();
        GenerateResponse response = client.post()
                .uri("/api/generate")
                .body(new GenerateRequest(properties.getModels().getOllama().getChatModel(), prompt, false))
                .retrieve()
                .body(GenerateResponse.class);
        if (response == null || response.response() == null || response.response().isBlank()) {
            throw new IllegalStateException("Chat provider returned empty response");
        }
        return response.response().trim();
    }

    private record GenerateRequest(String model, String prompt, boolean stream) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record GenerateResponse(String response) {
    }
}
