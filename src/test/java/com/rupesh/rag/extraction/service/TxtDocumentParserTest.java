package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class TxtDocumentParserTest {

    private final TxtDocumentParser parser = new TxtDocumentParser();

    @Test
    void parsesPlainTextAsSingleSectionDocument() throws Exception {
        Path txt = Files.createTempFile("rag-parser-", ".txt");
        Files.writeString(txt, "  Enterprise RAG needs deterministic chunks.\n");

        ParsedDocument parsed = parser.parse(txt, "notes.txt", "text/plain");

        assertThat(parsed.getFileName()).isEqualTo("notes.txt");
        assertThat(parsed.getMimeType()).isEqualTo("text/plain");
        assertThat(parsed.getPageCount()).isEqualTo(1);
        assertThat(parsed.isOcrSuggested()).isFalse();
        assertThat(parsed.getFullText()).isEqualTo("Enterprise RAG needs deterministic chunks.");
        assertThat(parsed.getMetadata()).containsEntry("parserId", "txt-parser-v1");
        assertThat(parsed.getSections()).hasSize(1);
        assertThat(parsed.getSections().getFirst().getSectionPath()).isEqualTo("notes.txt");
        assertThat(parsed.getSections().getFirst().getContent()).isEqualTo("Enterprise RAG needs deterministic chunks.");
    }
}
