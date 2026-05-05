package com.rupesh.rag.generation.spi;

import java.util.List;
import java.util.function.Consumer;

public interface AnswerGenerator {

    String generate(String query, String prompt, List<String> citations);

    default String generateStreaming(
            String query,
            String prompt,
            List<String> citations,
            Consumer<String> tokenConsumer) {
        String answer = generate(query, prompt, citations);
        tokenConsumer.accept(answer);
        return answer;
    }
}
