package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CsvDocumentParserTest {

    private final CsvDocumentParser parser = new CsvDocumentParser();

    @Test
    void parsesCsvRowsIntoSections() throws Exception {
        Path csv = Files.createTempFile("rag-parser", ".csv");
        Files.writeString(csv, "name,team\nAlice,platform\nBob,retrieval\n");

        ParsedDocument parsed = parser.parse(csv, "people.csv", "text/csv");

        assertThat(parsed.getSections()).hasSize(2);
        assertThat(parsed.getSections().getFirst().getContent()).contains("name: Alice");
        assertThat(parsed.getMetadata()).containsEntry("rowCount", 2);
    }
}
