package com.rupesh.rag.chunk.service;

import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.common.util.TokenCounter;
import com.rupesh.rag.common.util.TokenCounter.Measurement;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.structuring.model.SectionContent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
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
        validateLimits(targetTokens, minTokens, overlapTokens, maxTokens);
        targetTokens = Math.min(targetTokens, maxTokens);

        List<MeasuredText> rawChunks = splitRecursive(text.trim(), targetTokens, minTokens, maxTokens);
        return applyOverlap(rawChunks, overlapTokens, maxTokens).stream()
                .map(chunk -> ChunkSlice.builder()
                        .content(chunk.content())
                        .sectionTitle(section.getSectionTitle())
                        .subsectionTitle(section.getSubsectionTitle())
                        .pageNumber(section.getPageNumber())
                        .contentKind(section.getContentKind())
                        .sectionPath(section.getSectionPath())
                        .tokenCount(chunk.tokens())
                        .build())
                .toList();
    }

    private void validateLimits(int targetTokens, int minTokens, int overlapTokens, int maxTokens) {
        if (targetTokens <= 0 || maxTokens <= 0) {
            throw new IllegalArgumentException("Chunk target and maximum token counts must be positive");
        }
        if (minTokens < 0 || overlapTokens < 0) {
            throw new IllegalArgumentException("Chunk minimum and overlap token counts cannot be negative");
        }
    }

    private List<MeasuredText> splitRecursive(String text, int targetTokens, int minTokens, int maxTokens) {
        MeasuredText measuredText = measured(text);
        if (measuredText.tokens() <= maxTokens) {
            return List.of(measuredText);
        }

        List<String> paragraphs = splitParagraphs(text);
        if (paragraphs.size() > 1) {
            return mergeUnits(paragraphs, targetTokens, minTokens, maxTokens);
        }

        List<String> sentences = splitSentences(text);
        if (sentences.size() > 1) {
            return mergeUnits(sentences, targetTokens, minTokens, maxTokens);
        }

        return splitByTokenWindow(text, targetTokens);
    }

    private List<MeasuredText> mergeUnits(List<String> units, int targetTokens, int minTokens, int maxTokens) {
        List<MeasuredText> chunks = new ArrayList<>();
        StringBuilder currentContent = new StringBuilder();
        Measurement currentMeasurement = null;

        for (String unit : units) {
            if (unit.isBlank()) {
                continue;
            }
            MeasuredText measuredUnit = measured(unit);
            if (measuredUnit.tokens() > maxTokens) {
                flush(chunks, currentContent, currentMeasurement);
                currentMeasurement = null;
                chunks.addAll(splitRecursive(unit, targetTokens, minTokens, maxTokens));
                continue;
            }

            if (currentMeasurement == null) {
                currentContent.append(unit);
                currentMeasurement = measuredUnit.measurement();
                continue;
            }

            Measurement candidate = currentMeasurement.append(measuredUnit.measurement(), 2);
            if (candidate.estimatedTokens() <= targetTokens) {
                currentContent.append("\n\n").append(unit);
                currentMeasurement = candidate;
            } else {
                flush(chunks, currentContent, currentMeasurement);
                currentContent.append(unit);
                currentMeasurement = measuredUnit.measurement();
            }
        }

        if (currentMeasurement != null) {
            MeasuredText trailing = new MeasuredText(currentContent.toString(), currentMeasurement);
            if (!chunks.isEmpty()
                    && trailing.tokens() < minTokens
                    && chunks.getLast().measurement().append(trailing.measurement(), 2).estimatedTokens() <= maxTokens) {
                int lastIndex = chunks.size() - 1;
                MeasuredText previous = chunks.getLast();
                chunks.set(lastIndex, new MeasuredText(
                        previous.content() + "\n\n" + trailing.content(),
                        previous.measurement().append(trailing.measurement(), 2)));
            } else {
                chunks.add(trailing);
            }
        }
        return chunks;
    }

    private void flush(List<MeasuredText> chunks, StringBuilder content, Measurement measurement) {
        if (measurement != null) {
            chunks.add(new MeasuredText(content.toString(), measurement));
            content.setLength(0);
        }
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

    private List<MeasuredText> splitByTokenWindow(String text, int targetTokens) {
        List<MeasuredText> chunks = new ArrayList<>();
        StringBuilder currentContent = new StringBuilder();
        Measurement currentMeasurement = null;
        int index = 0;

        while (index < text.length()) {
            while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
                index++;
            }
            if (index >= text.length()) {
                break;
            }
            int wordStart = index;
            while (index < text.length() && !Character.isWhitespace(text.charAt(index))) {
                index++;
            }
            Measurement wordMeasurement = new Measurement(index - wordStart, 1);

            if (wordMeasurement.estimatedTokens() > targetTokens) {
                flush(chunks, currentContent, currentMeasurement);
                currentMeasurement = null;
                chunks.addAll(splitLongToken(text.substring(wordStart, index), targetTokens));
                continue;
            }

            if (currentMeasurement == null) {
                currentContent.append(text, wordStart, index);
                currentMeasurement = wordMeasurement;
                continue;
            }

            Measurement candidate = currentMeasurement.append(wordMeasurement, 1);
            if (candidate.estimatedTokens() <= targetTokens) {
                currentContent.append(' ').append(text, wordStart, index);
                currentMeasurement = candidate;
            } else {
                flush(chunks, currentContent, currentMeasurement);
                currentContent.append(text, wordStart, index);
                currentMeasurement = wordMeasurement;
            }
        }

        flush(chunks, currentContent, currentMeasurement);
        return chunks;
    }

    private List<MeasuredText> splitLongToken(String token, int targetTokens) {
        List<MeasuredText> chunks = new ArrayList<>();
        int maxCharacters = targetTokens > Integer.MAX_VALUE / 4
                ? Integer.MAX_VALUE
                : targetTokens * 4;
        int start = 0;
        while (start < token.length()) {
            int end = Math.min(token.length(), start + maxCharacters);
            if (end < token.length() && Character.isHighSurrogate(token.charAt(end - 1))) {
                end--;
            }
            String part = token.substring(start, end);
            chunks.add(measured(part));
            start = end;
        }
        return chunks;
    }

    private List<MeasuredText> applyOverlap(List<MeasuredText> chunks, int overlapTokens, int maxTokens) {
        if (chunks.size() <= 1 || overlapTokens <= 0) {
            return chunks;
        }

        List<MeasuredText> overlapped = new ArrayList<>();
        overlapped.add(chunks.getFirst());

        for (int i = 1; i < chunks.size(); i++) {
            MeasuredText current = chunks.get(i);
            MeasuredText overlapPrefix = tailByTokens(chunks.get(i - 1), current, overlapTokens, maxTokens);
            if (overlapPrefix == null) {
                overlapped.add(current);
            } else {
                overlapped.add(new MeasuredText(
                        overlapPrefix.content() + "\n" + current.content(),
                        overlapPrefix.measurement().append(current.measurement(), 1)));
            }
        }
        return overlapped;
    }

    private MeasuredText tailByTokens(
            MeasuredText previous, MeasuredText current, int tokenLimit, int maxTokens) {
        Deque<String> words = new ArrayDeque<>();
        Measurement tailMeasurement = null;
        String content = previous.content();
        int index = content.length();

        while (index > 0) {
            while (index > 0 && Character.isWhitespace(content.charAt(index - 1))) {
                index--;
            }
            if (index == 0) {
                break;
            }
            int wordEnd = index;
            while (index > 0 && !Character.isWhitespace(content.charAt(index - 1))) {
                index--;
            }
            String word = content.substring(index, wordEnd);
            Measurement wordMeasurement = TokenCounter.measure(word);
            Measurement candidate = tailMeasurement == null
                    ? wordMeasurement
                    : wordMeasurement.append(tailMeasurement, 1);
            Measurement combined = candidate.append(current.measurement(), 1);
            if (candidate.estimatedTokens() > tokenLimit || combined.estimatedTokens() > maxTokens) {
                break;
            }
            words.addFirst(word);
            tailMeasurement = candidate;
        }

        if (tailMeasurement == null) {
            return null;
        }
        return new MeasuredText(String.join(" ", words), tailMeasurement);
    }

    private MeasuredText measured(String content) {
        return new MeasuredText(content, TokenCounter.measure(content));
    }

    private record MeasuredText(String content, Measurement measurement) {

        private int tokens() {
            return measurement.estimatedTokens();
        }
    }
}
