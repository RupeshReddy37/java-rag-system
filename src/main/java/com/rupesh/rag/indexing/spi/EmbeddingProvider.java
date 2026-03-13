package com.rupesh.rag.indexing.spi;

import java.util.List;

public interface EmbeddingProvider {

    String providerId();

    String modelId();

    List<Float> embed(String text);

    List<List<Float>> embedBatch(List<String> texts);
}
