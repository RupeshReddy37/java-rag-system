package com.rupesh.rag.chunk.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.common.util.TokenCounter;
import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EnterpriseChunkingStrategyTest {

    @Test
    void chunksParsedSectionsWhilePreservingMetadata() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getChunking().setTargetTokens(20);
        properties.getChunking().setMaxTokens(25);
        properties.getChunking().setMinTokens(5);
        properties.getChunking().setOverlapTokens(0);

        EnterpriseChunkingStrategy strategy = new EnterpriseChunkingStrategy(new RecursiveChunker(properties));

        ParsedDocument parsedDocument = ParsedDocument.builder()
                .fileName("design.txt")
                .sections(List.of(ParsedSection.builder()
                        .sectionTitle("Architecture")
                        .subsectionTitle("Ingestion")
                        .sectionPath("design.txt > Architecture > Ingestion")
                        .contentKind("PROSE")
                        .content("One two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty twentyone twentytwo.")
                        .metadata(Map.of())
                        .build()))
                .build();

        List<ChunkSlice> chunks = strategy.chunk(parsedDocument);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks).allSatisfy(chunk -> {
            assertThat(chunk.getSectionTitle()).isEqualTo("Architecture");
            assertThat(chunk.getSubsectionTitle()).isEqualTo("Ingestion");
            assertThat(chunk.getSectionPath()).isEqualTo("design.txt > Architecture > Ingestion");
            assertThat(chunk.getContentKind()).isEqualTo("PROSE");
            assertThat(chunk.getTokenCount()).isEqualTo(TokenCounter.estimate(chunk.getContent()));
            assertThat(chunk.getTokenCount()).isLessThanOrEqualTo(25);
        });
    }
}
