package com.rupesh.rag.generation.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.generation.spi.ChatProvider;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.ProviderCallExecutor;
import java.util.List;
import java.util.Map;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class OpenAiResponsesChatProvider implements ChatProvider {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;
    private final ProviderCallExecutor providerCallExecutor;
    private final ObjectMapper objectMapper;

    @Override
    public String providerId() {
        return "openai";
    }

    @Override
    public String generate(String prompt) {
        return providerCallExecutor.execute(providerId(), false, () -> request(prompt));
    }

    @Override
    public String generateStreaming(String prompt, Consumer<String> tokenConsumer) {
        return providerCallExecutor.execute(providerId(), false, () -> requestStreaming(prompt, tokenConsumer));
    }

    private String request(String prompt) {
        EnterpriseRagProperties.OpenAi openAi = properties.getModels().getOpenAi();
        ResponsesEnvelope response = restClientBuilder.clone().baseUrl(openAi.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + required(openAi.getApiKey()))
                .build()
                .post()
                .uri("/v1/responses")
                .body(Map.of("model", openAi.getChatModel(), "input", prompt))
                .retrieve()
                .body(ResponsesEnvelope.class);
        if (response == null || response.output() == null) {
            throw new IllegalStateException("OpenAI Responses API returned no output");
        }
        String text = response.output().stream()
                .filter(item -> item.content() != null)
                .flatMap(item -> item.content().stream())
                .filter(content -> "output_text".equals(content.type()))
                .map(ResponseContent::text)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("OpenAI Responses API returned no output text"));
        return text.trim();
    }

    private String requestStreaming(String prompt, Consumer<String> tokenConsumer) {
        EnterpriseRagProperties.OpenAi openAi = properties.getModels().getOpenAi();
        return restClientBuilder.clone().baseUrl(openAi.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + required(openAi.getApiKey()))
                .build()
                .post()
                .uri("/v1/responses")
                .body(Map.of("model", openAi.getChatModel(), "input", prompt, "stream", true))
                .exchange((request, response) -> {
                    StringBuilder answer = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (!line.startsWith("data:")) {
                                continue;
                            }
                            String data = line.substring("data:".length()).trim();
                            if (data.isBlank() || "[DONE]".equals(data)) {
                                continue;
                            }
                            StreamingEvent event = objectMapper.readValue(data, StreamingEvent.class);
                            if ("response.output_text.delta".equals(event.type())
                                    && event.delta() != null && !event.delta().isEmpty()) {
                                answer.append(event.delta());
                                tokenConsumer.accept(event.delta());
                            }
                        }
                    }
                    if (answer.isEmpty()) {
                        throw new IllegalStateException("OpenAI Responses API returned no streamed output text");
                    }
                    return answer.toString().trim();
                });
    }

    private static String required(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("OPENAI_API_KEY is required for the OpenAI chat provider");
        }
        return apiKey.trim();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ResponsesEnvelope(List<ResponseOutput> output) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ResponseOutput(List<ResponseContent> content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ResponseContent(String type, String text) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record StreamingEvent(String type, String delta) {
    }
}
