package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.spi.DocumentParser;
import com.rupesh.rag.extraction.spi.OcrExtractor;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ParserRouterTest {

    @Test
    void detectsMimeTypeAndRoutesToMatchingParserWhenMimeIsMissing() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        ParserRouter router = new ParserRouter(
                List.of(new TxtDocumentParser()),
                List.of(new NoopOcrExtractor()),
                properties);

        Path txt = Files.createTempFile("router-", ".txt");
        Files.writeString(txt, "router selected txt parser");

        ParsedDocument parsed = router.parse(txt, "router.txt", null);

        assertThat(parsed.getMetadata()).containsEntry("parserId", "txt-parser-v1");
        assertThat(parsed.getFullText()).isEqualTo("router selected txt parser");
    }

    @Test
    void runOcrHonorsFeatureFlagsAndSelectedProvider() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setEnableOcr(true);
        properties.getOcr().setEnabled(true);
        properties.getOcr().setProvider("test-ocr");
        TestOcrExtractor extractor = new TestOcrExtractor();
        ParserRouter router = new ParserRouter(List.of(new TxtDocumentParser()), List.of(extractor), properties);

        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("scan.pdf")
                .mimeType("application/pdf")
                .ocrSuggested(true)
                .pageCount(1)
                .fullText("")
                .languageCode("und")
                .sections(List.of())
                .metadata(Map.of("parserId", "pdf-parser-v1"))
                .build();

        ParsedDocument enriched = router.runOcr(Path.of("C:/tmp/scan.pdf"), "scan.pdf", "application/pdf", parsed);

        assertThat(extractor.invocationCount).isEqualTo(1);
        assertThat(enriched.getMetadata()).containsEntry("ocrProvider", "test-ocr");
    }

    @Test
    void parseFailsFastWhenNoParserSupportsFile() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        ParserRouter router = new ParserRouter(List.of(new TxtDocumentParser()), List.of(new NoopOcrExtractor()), properties);
        Path file = Files.createTempFile("router-", ".bin");
        Files.write(file, new byte[] {1, 2, 3});

        assertThatThrownBy(() -> router.parse(file, "blob.bin", "application/octet-stream"))
                .isInstanceOf(com.rupesh.rag.common.exception.InvalidFileException.class)
                .hasMessageContaining("Unsupported detected MIME type");
    }

    private static final class TestOcrExtractor implements OcrExtractor {
        private int invocationCount;

        @Override
        public String providerId() {
            return "test-ocr";
        }

        @Override
        public boolean supports(String mimeType, String fileName) {
            return true;
        }

        @Override
        public ParsedDocument enrich(Path path, ParsedDocument parsed) throws IOException {
            invocationCount++;
            return ParsedDocument.builder()
                    .fileName(parsed.getFileName())
                    .mimeType(parsed.getMimeType())
                    .pageCount(parsed.getPageCount())
                    .ocrSuggested(parsed.isOcrSuggested())
                    .fullText(parsed.getFullText())
                    .languageCode(parsed.getLanguageCode())
                    .sections(parsed.getSections())
                    .metadata(Map.of("parserId", "pdf-parser-v1", "ocrProvider", providerId()))
                    .build();
        }
    }
}
