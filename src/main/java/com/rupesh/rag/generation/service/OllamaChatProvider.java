package com.rupesh.rag.generation.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.generation.spi.ChatProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.ProviderCallExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

@Service
@RequiredArgsConstructor
public class OllamaChatProvider implements ChatProvider {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;
    private final ProviderCallExecutor providerCallExecutor;

    @Override
    public String providerId() {
        return "ollama";
    }

    @Override
    public String generate(String prompt) {
        return providerCallExecutor.execute(providerId(), false, () -> request(prompt));
    }

    private String request(String prompt) {
        RestClient client = restClientBuilder.clone().baseUrl(properties.getModels().getOllama().getBaseUrl()).build();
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

    @Override
    public String generateStreaming(String prompt, Consumer<String> tokenConsumer) {
        return providerCallExecutor.execute(providerId(), false, () -> requestStreaming(prompt, tokenConsumer));
    }

    private String requestStreaming(String prompt, Consumer<String> tokenConsumer) {
        RestClient client = restClientBuilder.clone().baseUrl(properties.getModels().getOllama().getBaseUrl()).build();
        return client.post()
                .uri("/api/generate")
                .body(new GenerateRequest(properties.getModels().getOllama().getChatModel(), prompt, true))
                .exchange((request, response) -> {
                    StringBuilder answer = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (line.isBlank()) {
                                continue;
                            }
                            GenerateResponse chunk = objectMapper.readValue(line, GenerateResponse.class);
                            if (chunk.response() != null && !chunk.response().isEmpty()) {
                                answer.append(chunk.response());
                                tokenConsumer.accept(chunk.response());
                            }
                        }
                    }
                    if (answer.isEmpty()) {
                        throw new IllegalStateException("Chat provider returned empty streamed response");
                    }
                    return answer.toString().trim();
                });
    }

    private record GenerateRequest(String model, String prompt, boolean stream) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record GenerateResponse(String response) {
    }
}
