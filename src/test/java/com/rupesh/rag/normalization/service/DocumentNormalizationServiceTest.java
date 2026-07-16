package com.rupesh.rag.normalization.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DocumentNormalizationServiceTest {

    private final DocumentNormalizationService service = new DocumentNormalizationService();

    @Test
    void normalizeCleansWhitespaceAndPreservesMetadata() {
        ParsedDocument parsedDocument = ParsedDocument.builder()
                .fileName("spec.txt")
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText("Title\u00A0 \r\n\r\nBody\t\tvalue")
                .sections(List.of(ParsedSection.builder()
                        .sectionTitle("  Header ")
                        .sectionPath(" spec.txt  >  Header ")
                        .contentKind("TEXT")
                        .content("Line 1\r\n\r\n\r\nLine 2")
                        .metadata(Map.of("page", 1))
                        .build()))
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();

        ParsedDocument normalized = service.normalize(parsedDocument);

        assertThat(normalized.getFullText()).isEqualTo("Title\n\nBody value");
        assertThat(normalized.getSections()).singleElement().satisfies(section -> {
            assertThat(section.getSectionTitle()).isEqualTo("Header");
            assertThat(section.getContent()).isEqualTo("Line 1\n\nLine 2");
            assertThat(section.getMetadata()).containsEntry("page", 1);
        });
        assertThat(normalized.getMetadata())
                .containsEntry("parserId", "txt-parser-v1")
                .containsEntry("normalizerId", "enterprise-normalizer-v1");
    }
}
