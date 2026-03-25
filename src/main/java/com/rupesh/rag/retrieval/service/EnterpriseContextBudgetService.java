package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.common.util.TokenCounter;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class EnterpriseContextBudgetService {

    private static final int CHARS_PER_TOKEN = 4;

    private final EnterpriseRagProperties properties;

    public EnterpriseContextBudgetService(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    public TrimResult trimToBudget(List<RetrievedChunk> chunks) {
        int maxTokens = properties.getRetrieval().getMaxContextTokens();
        List<RetrievedChunk> kept = new ArrayList<>();
        int used = 0;

        for (RetrievedChunk chunk : chunks) {
            int chunkTokens = TokenCounter.estimate(chunk.getContent());
            if (used + chunkTokens <= maxTokens) {
                kept.add(chunk);
                used += chunkTokens;
                continue;
            }

            int remaining = maxTokens - used;
            if (remaining <= 0) {
                break;
            }

            RetrievedChunk truncated = truncateToTokenBudget(chunk, remaining);
            if (truncated != null) {
                kept.add(truncated);
                used += TokenCounter.estimate(truncated.getContent());
            }
            break;
        }

        return new TrimResult(kept, used);
    }

    private RetrievedChunk truncateToTokenBudget(RetrievedChunk chunk, int tokenBudget) {
        String content = chunk.getContent();
        if (content == null || content.isBlank() || tokenBudget <= 0) {
            return null;
        }

        int maxChars = Math.max(1, tokenBudget * CHARS_PER_TOKEN);
        if (content.length() <= maxChars) {
            return chunk;
        }

        return RetrievedChunk.builder()
                .chunkId(chunk.getChunkId())
                .documentId(chunk.getDocumentId())
                .chunkIndex(chunk.getChunkIndex())
                .sectionTitle(chunk.getSectionTitle())
                .subsectionTitle(chunk.getSubsectionTitle())
                .pageNumber(chunk.getPageNumber())
                .fileName(chunk.getFileName())
                .documentTitle(chunk.getDocumentTitle())
                .content(content.substring(0, maxChars).trim() + "...")
                .vectorScore(chunk.getVectorScore())
                .rerankScore(chunk.getRerankScore())
                .neighborExpanded(chunk.isNeighborExpanded())
                .build();
    }

    public record TrimResult(List<RetrievedChunk> chunks, int tokenCount) {
    }
}
