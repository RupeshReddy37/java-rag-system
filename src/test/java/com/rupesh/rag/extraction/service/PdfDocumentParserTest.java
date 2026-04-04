package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.Test;

class PdfDocumentParserTest {

    private final PdfDocumentParser parser = new PdfDocumentParser();

    @Test
    void parseDigitalPdfCapturesTextAndAvoidsOcrSuggestion() throws Exception {
        Path pdf = Files.createTempFile("rag-digital-", ".pdf");

        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.beginText();
                contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                contentStream.newLineAtOffset(72, 720);
                contentStream.showText("Enterprise RAG requires hybrid retrieval and strong metadata.");
                contentStream.endText();
            }
            document.save(pdf.toFile());
        }

        ParsedDocument parsed = parser.parse(pdf, "policy.pdf", "application/pdf");

        assertThat(parsed.getPageCount()).isEqualTo(1);
        assertThat(parsed.isOcrSuggested()).isFalse();
        assertThat(parsed.getFullText()).contains("Enterprise RAG requires hybrid retrieval");
        assertThat(parsed.getMetadata())
                .containsEntry("parserId", "pdf-parser-v1")
                .containsEntry("pageCount", 1)
                .containsEntry("imageCount", 0);
    }

    @Test
    void parseImageOnlyPdfSuggestsOcr() throws Exception {
        Path pdf = Files.createTempFile("rag-scanned-", ".pdf");

        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            BufferedImage image = sampleImage();
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.drawImage(LosslessFactory.createFromImage(document, image), 72, 500, 120, 60);
            }
            document.save(pdf.toFile());
        }

        ParsedDocument parsed = parser.parse(pdf, "scan.pdf", "application/pdf");

        assertThat(parsed.isOcrSuggested()).isTrue();
        assertThat(parsed.getMetadata())
                .containsEntry("parserId", "pdf-parser-v1")
                .containsEntry("pageCount", 1)
                .containsEntry("imageCount", 1);
    }

    private BufferedImage sampleImage() throws Exception {
        BufferedImage image = new BufferedImage(80, 30, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                image.setRGB(x, y, Color.WHITE.getRGB());
            }
        }
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", outputStream);
        }
        return image;
    }
}
