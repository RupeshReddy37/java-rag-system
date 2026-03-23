package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import com.rupesh.rag.retrieval.spi.Reranker;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class HeuristicReranker implements Reranker {

    private final EnterpriseRagProperties properties;

    public HeuristicReranker(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @Override
    public String providerId() {
        return "heuristic";
    }

    @Override
    public List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int limit) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Set<String> tokens = tokenize(query);
        for (RetrievedChunk chunk : candidates) {
            Set<String> chunkTokens = tokenize(chunk.getContent());
            long overlap = tokens.stream().filter(chunkTokens::contains).count();
            double score = chunk.getVectorScore() + (tokens.isEmpty() ? 0.0 : (double) overlap / tokens.size());
            chunk.setRerankScore(score);
        }
        return candidates.stream()
                .sorted(Comparator.comparingDouble(RetrievedChunk::getRerankScore).reversed())
                .limit(limit)
                .toList();
    }

    private static Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        return List.of(text.toLowerCase(Locale.ROOT).split("\\W+")).stream()
                .filter(token -> token.length() > 2)
                .collect(Collectors.toSet());
    }
}
