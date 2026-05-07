package com.rupesh.rag.retrieval.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.platform.service.ProviderCallExecutor;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import com.rupesh.rag.retrieval.spi.Reranker;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class OllamaReranker implements Reranker {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;
    private final ObjectMapper objectMapper;
    private ProviderCallExecutor providerCallExecutor;

    @Autowired
    void setProviderCallExecutor(ProviderCallExecutor providerCallExecutor) {
        this.providerCallExecutor = providerCallExecutor;
    }

    @Override
    public String providerId() {
        return "ollama";
    }

    @Override
    public List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int limit) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<RetrievedChunk> working = new ArrayList<>(candidates.stream().limit(Math.max(limit * 2, limit)).toList());
        Map<Integer, Double> llmScores = providerCallExecutor == null
                ? requestScores(query, working)
                : providerCallExecutor.execute(providerId(), true, () -> requestScores(query, working));
        double blendWeight = clampBlendWeight(properties.getRetrieval().getRerankerBlendWeight());

        for (int index = 0; index < working.size(); index++) {
            RetrievedChunk chunk = working.get(index);
            double llmScore = llmScores.getOrDefault(index, normalize(chunk.getVectorScore()));
            double retrievalScore = normalize(Math.max(chunk.getRerankScore(), chunk.getVectorScore()));
            chunk.setRerankScore((blendWeight * llmScore) + ((1.0d - blendWeight) * retrievalScore));
        }

        return working.stream()
                .sorted(Comparator.comparingDouble(RetrievedChunk::getRerankScore).reversed())
                .limit(limit)
                .toList();
    }

    protected Map<Integer, Double> requestScores(String query, List<RetrievedChunk> candidates) {
        RestClient client = restClientBuilder.clone().baseUrl(properties.getModels().getOllama().getBaseUrl()).build();
        String prompt = buildPrompt(query, candidates);
        GenerateResponse response = client.post()
                .uri("/api/generate")
                .body(new GenerateRequest(properties.getModels().getOllama().getRerankerModel(), prompt, false, Map.of("temperature", 0)))
                .retrieve()
                .body(GenerateResponse.class);
        if (response == null || response.response() == null || response.response().isBlank()) {
            throw new IllegalStateException("Reranker provider returned empty response");
        }
        return parseScores(response.response(), candidates.size());
    }

    private String buildPrompt(String query, List<RetrievedChunk> candidates) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("You are a retrieval reranker. Score each candidate for relevance to the query from 0.0 to 1.0.\n");
        prompt.append("Return strict JSON only with the shape {\"scores\":[{\"candidateIndex\":0,\"score\":0.0}]}\n");
        prompt.append("Prefer grounded factual overlap, exact topic alignment, and answerability.\n");
        prompt.append("Query:\n").append(query).append("\n\nCandidates:\n");
        for (int index = 0; index < candidates.size(); index++) {
            RetrievedChunk candidate = candidates.get(index);
            prompt.append("Candidate ").append(index).append(":\n");
            prompt.append("Title: ").append(nullSafe(candidate.getDocumentTitle())).append("\n");
            prompt.append("Section: ").append(nullSafe(candidate.getSectionTitle())).append("\n");
            prompt.append("Subsection: ").append(nullSafe(candidate.getSubsectionTitle())).append("\n");
            prompt.append("Content:\n").append(truncate(nullSafe(candidate.getContent()), 1800)).append("\n\n");
        }
        return prompt.toString();
    }

    private Map<Integer, Double> parseScores(String responseBody, int candidateCount) {
        try {
            ScoreEnvelope envelope = objectMapper.readValue(extractJson(responseBody), ScoreEnvelope.class);
            Map<Integer, Double> scores = new LinkedHashMap<>();
            if (envelope.scores() != null) {
                for (ScoreEntry score : envelope.scores()) {
                    if (score == null || score.candidateIndex() == null || score.score() == null) {
                        continue;
                    }
                    if (score.candidateIndex() < 0 || score.candidateIndex() >= candidateCount) {
                        continue;
                    }
                    scores.put(score.candidateIndex(), normalize(score.score()));
                }
            }
            if (scores.isEmpty()) {
                throw new IllegalStateException("Reranker provider returned no valid scores");
            }
            return scores;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse reranker response", ex);
        }
    }

    private String extractJson(String responseBody) {
        int start = responseBody.indexOf('{');
        int end = responseBody.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return responseBody.substring(start, end + 1);
        }
        return responseBody;
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private static String truncate(String value, int maxLength) {
        if (value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private static double clampBlendWeight(double weight) {
        return Math.max(0.0d, Math.min(1.0d, weight));
    }

    private static double normalize(double score) {
        if (Double.isNaN(score) || Double.isInfinite(score)) {
            return 0.0d;
        }
        if (score < 0.0d) {
            return 0.0d;
        }
        if (score > 1.0d) {
            return 1.0d / (1.0d + Math.exp(-score));
        }
        return score;
    }

    private record GenerateRequest(String model, String prompt, boolean stream, Map<String, Object> options) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record GenerateResponse(String response) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ScoreEnvelope(List<ScoreEntry> scores) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ScoreEntry(Integer candidateIndex, Double score) {
    }
}
