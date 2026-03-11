package com.rupesh.rag.chunk.service;

import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.common.util.TokenCounter;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.structuring.model.SectionContent;
import lombok.RequiredArgsConstructor;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RecursiveChunker {

    private static final Pattern SENTENCE_SPLIT = Pattern.compile("(?<=[.!?])\\s+");

    private final EnterpriseRagProperties properties;

    public List<ChunkSlice> chunk(SectionContent section) {
        String text = section.getContent();
        if (text == null || text.isBlank()) {
            return List.of();
        }

        EnterpriseRagProperties.Chunking chunking = properties.getChunking();
        int targetTokens = chunking.getTargetTokens();
        int minTokens = chunking.getMinTokens();
        int overlapTokens = chunking.getOverlapTokens();
        int maxTokens = chunking.getMaxTokens();

        List<String> rawChunks = splitRecursive(text.trim(), targetTokens, minTokens, maxTokens);
        return applyOverlap(rawChunks, overlapTokens).stream()
                .map(chunk -> ChunkSlice.builder()
                        .content(chunk)
                        .sectionTitle(section.getSectionTitle())
                        .subsectionTitle(section.getSubsectionTitle())
                        .pageNumber(section.getPageNumber())
                        .contentKind(section.getContentKind())
                        .sectionPath(section.getSectionPath())
                        .tokenCount(TokenCounter.estimate(chunk))
                        .build())
                .toList();
    }

    private List<String> splitRecursive(String text, int targetTokens, int minTokens, int maxTokens) {
        int tokens = TokenCounter.estimate(text);
        if (tokens <= maxTokens) {
            return List.of(text);
        }

        List<String> paragraphs = splitParagraphs(text);
        if (paragraphs.size() > 1) {
            List<String> merged = mergeUnits(paragraphs, targetTokens, minTokens, maxTokens);
            if (merged.stream().anyMatch(part -> TokenCounter.estimate(part) > maxTokens)) {
                return splitOversized(merged, targetTokens, minTokens, maxTokens);
            }
            return merged;
        }

        List<String> sentences = splitSentences(text);
        if (sentences.size() > 1) {
            List<String> merged = mergeUnits(sentences, targetTokens, minTokens, maxTokens);
            if (merged.stream().anyMatch(part -> TokenCounter.estimate(part) > maxTokens)) {
                return splitOversized(merged, targetTokens, minTokens, maxTokens);
            }
            return merged;
        }

        return splitByTokenWindow(text, targetTokens);
    }

    private List<String> splitOversized(List<String> chunks, int targetTokens, int minTokens, int maxTokens) {
        List<String> result = new ArrayList<>();
        for (String chunk : chunks) {
            if (TokenCounter.estimate(chunk) <= maxTokens) {
                result.add(chunk);
            } else {
                result.addAll(splitRecursive(chunk, targetTokens, minTokens, maxTokens));
            }
        }
        return result;
    }

    private List<String> mergeUnits(List<String> units, int targetTokens, int minTokens, int maxTokens) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        for (String unit : units) {
            if (unit.isBlank()) {
                continue;
            }
            String candidate = current.isEmpty() ? unit : current + "\n\n" + unit;
            if (TokenCounter.estimate(candidate) <= targetTokens) {
                current = new StringBuilder(candidate);
            } else {
                if (!current.isEmpty()) {
                    chunks.add(current.toString().trim());
                }
                if (TokenCounter.estimate(unit) > maxTokens) {
                    chunks.addAll(splitRecursive(unit, targetTokens, minTokens, maxTokens));
                    current = new StringBuilder();
                } else {
                    current = new StringBuilder(unit);
                }
            }
        }

        if (!current.isEmpty()) {
            String trailing = current.toString().trim();
            if (!chunks.isEmpty()
                    && TokenCounter.estimate(trailing) < minTokens
                    && TokenCounter.estimate(chunks.getLast() + "\n\n" + trailing) <= maxTokens) {
                int lastIndex = chunks.size() - 1;
                chunks.set(lastIndex, chunks.getLast() + "\n\n" + trailing);
            } else {
                chunks.add(trailing);
            }
        }
        return chunks;
    }

    private List<String> splitParagraphs(String text) {
        String[] parts = text.split("\\n\\s*\\n");
        List<String> paragraphs = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isBlank()) {
                paragraphs.add(trimmed);
            }
        }
        if (paragraphs.isEmpty()) {
            paragraphs.add(text.trim());
        }
        return paragraphs;
    }

    private List<String> splitSentences(String text) {
        String[] parts = SENTENCE_SPLIT.split(text);
        List<String> sentences = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isBlank()) {
                sentences.add(trimmed);
            }
        }
        if (sentences.isEmpty()) {
            sentences.add(text.trim());
        }
        return sentences;
    }

    private List<String> splitByTokenWindow(String text, int targetTokens) {
        List<String> chunks = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder current = new StringBuilder();

        for (String word : words) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (TokenCounter.estimate(candidate) <= targetTokens) {
                current = new StringBuilder(candidate);
            } else {
                if (!current.isEmpty()) {
                    chunks.add(current.toString().trim());
                }
                current = new StringBuilder(word);
            }
        }

        if (!current.isEmpty()) {
            chunks.add(current.toString().trim());
        }
        return chunks;
    }

    private List<String> applyOverlap(List<String> chunks, int overlapTokens) {
        if (chunks.size() <= 1 || overlapTokens <= 0) {
            return chunks;
        }

        List<String> overlapped = new ArrayList<>();
        overlapped.add(chunks.getFirst());

        for (int i = 1; i < chunks.size(); i++) {
            String previous = chunks.get(i - 1);
            String overlapPrefix = tailByTokens(previous, overlapTokens);
            String merged = overlapPrefix.isBlank()
                    ? chunks.get(i)
                    : overlapPrefix + "\n" + chunks.get(i);
            overlapped.add(merged.trim());
        }
        return overlapped;
    }

    private String tailByTokens(String text, int tokenLimit) {
        String[] words = text.split("\\s+");
        StringBuilder tail = new StringBuilder();
        int tokens = 0;

        for (int i = words.length - 1; i >= 0; i--) {
            String candidate = tail.isEmpty() ? words[i] : words[i] + " " + tail;
            int estimate = TokenCounter.estimate(candidate);
            if (estimate > tokenLimit && !tail.isEmpty()) {
                break;
            }
            tail = new StringBuilder(candidate);
            tokens = estimate;
            if (tokens >= tokenLimit) {
                break;
            }
        }
        return tail.toString().trim();
    }
}
