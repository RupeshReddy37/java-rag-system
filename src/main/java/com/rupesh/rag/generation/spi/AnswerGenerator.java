package com.rupesh.rag.generation.spi;

import java.util.List;

public interface AnswerGenerator {

    String generate(String query, String prompt, List<String> citations);
}
