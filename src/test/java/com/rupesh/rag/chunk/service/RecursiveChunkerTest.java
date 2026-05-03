package com.rupesh.rag.chunk.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.common.util.TokenCounter;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.structuring.model.SectionContent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RecursiveChunkerTest {

    @Test
    void enforcesMaximumAfterAddingOverlapAndPreservesOrderedCoverage() {
        RecursiveChunker chunker = chunker(8, 2, 10, 4);
        List<String> sourceWords = IntStream.rangeClosed(1, 40).mapToObj(i -> "w" + i).toList();

        List<ChunkSlice> chunks = chunker.chunk(section(String.join(" ", sourceWords)));

        assertThat(chunks).hasSizeGreaterThan(2);
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.getTokenCount()).isEqualTo(TokenCounter.estimate(chunk.getContent()));
            assertThat(chunk.getTokenCount()).isLessThanOrEqualTo(10);
        });
        assertThat(sharedWords(chunks.get(0), chunks.get(1))).isNotEmpty();
        assertFirstOccurrencesRemainOrdered(chunks, sourceWords);
    }

    @Test
    void preservesExactWordCoverageWithoutOverlapAcrossParagraphAndSentenceBoundaries() {
        RecursiveChunker chunker = chunker(7, 2, 9, 0);
        String source = "alpha beta gamma delta. epsilon zeta eta theta.\n\n"
                + "iota kappa lambda mu. nu xi omicron pi rho sigma.";

        List<ChunkSlice> chunks = chunker.chunk(section(source));
        List<String> reconstructed = chunks.stream()
                .flatMap(chunk -> Arrays.stream(chunk.getContent().split("\\s+")))
                .toList();

        assertThat(reconstructed).containsExactly(source.trim().split("\\s+"));
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.getTokenCount()).isLessThanOrEqualTo(9));
    }

    @Test
    void splitsAPathologicalSingleTokenWithoutLossOrOversizedChunks() {
        RecursiveChunker chunker = chunker(10, 0, 10, 0);
        String source = "x".repeat(10_003);

        List<ChunkSlice> chunks = chunker.chunk(section(source));

        assertThat(chunks).hasSizeGreaterThan(200);
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.getTokenCount()).isLessThanOrEqualTo(10));
        assertThat(chunks.stream().map(ChunkSlice::getContent).reduce("", String::concat)).isEqualTo(source);
    }

    @Test
    void preservesAllMetadataOnEveryProducedChunk() {
        RecursiveChunker chunker = chunker(5, 1, 7, 2);

        List<ChunkSlice> chunks = chunker.chunk(section(
                IntStream.rangeClosed(1, 30).mapToObj(i -> "item" + i).reduce((a, b) -> a + " " + b).orElseThrow()));

        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.getSectionTitle()).isEqualTo("Architecture");
            assertThat(chunk.getSubsectionTitle()).isEqualTo("Chunking");
            assertThat(chunk.getPageNumber()).isEqualTo(17);
            assertThat(chunk.getContentKind()).isEqualTo("PROSE");
            assertThat(chunk.getSectionPath()).isEqualTo("Architecture > Chunking");
        });
    }

    @Test
    void processesLargeInputWithinLinearScaleBudget() {
        RecursiveChunker chunker = chunker(600, 300, 700, 80);
        String source = IntStream.range(0, 100_000)
                .mapToObj(i -> "word" + i)
                .collect(Collectors.joining(" "));

        List<ChunkSlice> chunks = assertTimeout(Duration.ofSeconds(5), () -> chunker.chunk(section(source)));

        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.getTokenCount()).isLessThanOrEqualTo(700));
        assertFirstOccurrencesRemainOrdered(chunks, List.of("word0", "word25000", "word50000", "word75000", "word99999"));
    }

    private RecursiveChunker chunker(int target, int minimum, int maximum, int overlap) {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getChunking().setTargetTokens(target);
        properties.getChunking().setMinTokens(minimum);
        properties.getChunking().setMaxTokens(maximum);
        properties.getChunking().setOverlapTokens(overlap);
        return new RecursiveChunker(properties);
    }

    private SectionContent section(String content) {
        return SectionContent.builder()
                .sectionTitle("Architecture")
                .subsectionTitle("Chunking")
                .pageNumber(17)
                .contentKind("PROSE")
                .sectionPath("Architecture > Chunking")
                .content(content)
                .build();
    }

    private Set<String> sharedWords(ChunkSlice first, ChunkSlice second) {
        Set<String> firstWords = new HashSet<>(Arrays.asList(first.getContent().split("\\s+")));
        firstWords.retainAll(Arrays.asList(second.getContent().split("\\s+")));
        return firstWords;
    }

    private void assertFirstOccurrencesRemainOrdered(List<ChunkSlice> chunks, List<String> expectedWords) {
        List<String> observed = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ChunkSlice chunk : chunks) {
            for (String word : chunk.getContent().split("\\s+")) {
                if (seen.add(word)) {
                    observed.add(word);
                }
            }
        }
        int previousIndex = -1;
        for (String expectedWord : expectedWords) {
            int index = observed.indexOf(expectedWord);
            assertThat(index).isGreaterThan(previousIndex);
            previousIndex = index;
        }
    }
}
