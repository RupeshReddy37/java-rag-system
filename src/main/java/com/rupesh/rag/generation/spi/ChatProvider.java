package com.rupesh.rag.generation.spi;

public interface ChatProvider {

    String providerId();

    String generate(String prompt);
}
