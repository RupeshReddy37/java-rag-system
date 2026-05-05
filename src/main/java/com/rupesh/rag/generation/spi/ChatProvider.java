package com.rupesh.rag.generation.spi;

import java.util.function.Consumer;

public interface ChatProvider {

    String providerId();

    String generate(String prompt);

    default String generateStreaming(String prompt, Consumer<String> tokenConsumer) {
        String answer = generate(prompt);
        tokenConsumer.accept(answer);
        return answer;
    }
}
