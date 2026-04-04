package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;

class TesseractCliOcrExtractorTest {

    @Test
    void enrichPdfMergesOcrTextIntoDocumentAndMetadata() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        TesseractCliOcrExtractor extractor = new TesseractCliOcrExtractor(properties) {
            @Override
            protected OcrPageResult ocrPageImage(java.awt.image.BufferedImage image, int pageNumber) {
                return new OcrPageResult(pageNumber, "ocr text page " + pageNumber, 0.88d, "PDF_PAGE_IMAGE");
            }
        };

        Path pdfPath = Files.createTempFile("ocr-test-", ".pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(pdfPath.toFile());
        }

        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("scan.pdf")
                .mimeType("application/pdf")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(true)
                .fullText("")
                .sections(List.of())
                .metadata(Map.of("parserId", "pdf-parser-v1"))
                .build();

        ParsedDocument enriched = extractor.enrich(pdfPath, parsed);

        assertThat(enriched.getFullText()).contains("ocr text page 1");
        assertThat(enriched.isOcrSuggested()).isFalse();
        assertThat(enriched.getSections()).singleElement().satisfies(section -> {
            assertThat(section.getContentKind()).isEqualTo("OCR_TEXT");
            assertThat(section.getPageNumber()).isEqualTo(1);
            assertThat(section.getContent()).contains("ocr text page 1");
        });
        assertThat(enriched.getMetadata())
                .containsEntry("ocrApplied", true)
                .containsEntry("ocrProvider", "tesseract")
                .containsEntry("ocrPageCount", 1)
                .containsEntry("ocrNonBlankPageCount", 1);
    }
}
