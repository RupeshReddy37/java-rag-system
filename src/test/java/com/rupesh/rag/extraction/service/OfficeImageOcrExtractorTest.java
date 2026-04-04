package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

class OfficeImageOcrExtractorTest {

    @Test
    void enrichDocxMergesEmbeddedImageOcrText() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        TesseractCliOcrExtractor extractor = new TesseractCliOcrExtractor(properties) {
            @Override
            protected String runTesseract(Path imagePath, int pageNumber) {
                return "office ocr text " + pageNumber;
            }
        };

        Path docx = Files.createTempFile("office-ocr-", ".docx");
        byte[] imageBytes = samplePng();
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFRun run = document.createParagraph().createRun();
            run.addPicture(new ByteArrayInputStream(imageBytes), XWPFDocument.PICTURE_TYPE_PNG, "sample.png", Units.toEMU(64), Units.toEMU(64));
            try (var outputStream = Files.newOutputStream(docx)) {
                document.write(outputStream);
            }
        }

        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("sample.docx")
                .mimeType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(true)
                .fullText("document text")
                .sections(List.of())
                .metadata(Map.of("parserId", "office-parser-v2", "imageCount", 1))
                .build();

        ParsedDocument enriched = extractor.enrich(docx, parsed);

        assertThat(enriched.getFullText()).contains("document text").contains("office ocr text 1");
        assertThat(enriched.getSections()).singleElement().satisfies(section -> {
            assertThat(section.getContentKind()).isEqualTo("OCR_TEXT");
            assertThat(section.getContent()).contains("office ocr text 1");
        });
        assertThat(enriched.getMetadata())
                .containsEntry("ocrApplied", true)
                .containsEntry("ocrSourceKind", "OFFICE_EMBEDDED_IMAGE");
    }

    private byte[] samplePng() throws Exception {
        BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 20; x++) {
            for (int y = 0; y < 20; y++) {
                image.setRGB(x, y, Color.WHITE.getRGB());
            }
        }
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", outputStream);
            return outputStream.toByteArray();
        }
    }
}
