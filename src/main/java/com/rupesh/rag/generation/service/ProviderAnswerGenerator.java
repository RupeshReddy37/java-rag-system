package com.rupesh.rag.generation.service;

import com.rupesh.rag.generation.spi.AnswerGenerator;
import com.rupesh.rag.generation.spi.ChatProvider;
import java.util.List;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ProviderAnswerGenerator implements AnswerGenerator {

    private final ChatProviderRegistry chatProviderRegistry;

    @Override
    public String generate(String query, String prompt, List<String> citations) {
        return chatProviderRegistry.defaultProvider().generate(prompt);
    }

    @Override
    public String generateStreaming(
            String query,
            String prompt,
            List<String> citations,
            Consumer<String> tokenConsumer) {
        return chatProviderRegistry.defaultProvider().generateStreaming(prompt, tokenConsumer);
    }
}
