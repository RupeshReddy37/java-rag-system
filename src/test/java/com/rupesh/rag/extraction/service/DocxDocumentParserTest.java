package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

class DocxDocumentParserTest {

    private final DocxDocumentParser parser = new DocxDocumentParser();

    @Test
    void parseMarksDocxWithEmbeddedImageAsOcrSuggested() throws Exception {
        Path docx = Files.createTempFile("office-image-", ".docx");
        byte[] imageBytes = samplePng();

        try (XWPFDocument document = new XWPFDocument()) {
            XWPFRun run = document.createParagraph().createRun();
            run.addPicture(new ByteArrayInputStream(imageBytes), XWPFDocument.PICTURE_TYPE_PNG, "sample.png", Units.toEMU(64), Units.toEMU(64));
            try (var outputStream = Files.newOutputStream(docx)) {
                document.write(outputStream);
            }
        }

        var parsed = parser.parse(docx, "sample.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");

        assertThat(parsed.isOcrSuggested()).isTrue();
        assertThat(parsed.getMetadata()).containsEntry("imageCount", 1);
        assertThat(parsed.getMetadata()).containsEntry("officeFormat", "docx");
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
