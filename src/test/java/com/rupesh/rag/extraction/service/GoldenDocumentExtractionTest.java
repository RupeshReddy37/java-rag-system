package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.extraction.spi.OcrExtractor;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

class GoldenDocumentExtractionTest {

    @Test
    void goldenDocumentsProduceStableExtractionArtifactsAcrossSupportedFormats() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setEnableOcr(true);
        properties.getOcr().setEnabled(true);
        properties.getOcr().setProvider("golden-ocr");
        ParserRouter router = new ParserRouter(
                List.of(
                        new TxtDocumentParser(),
                        new PdfDocumentParser(),
                        new DocxDocumentParser(),
                        new CsvDocumentParser()),
                List.of(new GoldenOcrExtractor()),
                properties);

        ParsedDocument txt = router.parse(createTxt(), "architecture.txt", "text/plain");
        ParsedDocument digitalPdf = router.parse(createDigitalPdf(), "policy.pdf", "application/pdf");
        ParsedDocument docx = router.parse(
                createDocx(),
                "playbook.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        ParsedDocument doc = router.parse(createDoc(), "legacy.doc", "application/msword");
        ParsedDocument csv = router.parse(createCsv(), "teams.csv", "text/csv");
        ParsedDocument scannedPdf = router.runOcr(
                createScannedPdf(),
                "scan.pdf",
                "application/pdf",
                router.parse(createScannedPdf(), "scan.pdf", "application/pdf"));

        assertThat(txt.getFullText()).isEqualTo("Enterprise RAG platform architecture and retrieval controls.");
        assertThat(txt.getSections()).extracting(ParsedSection::getSectionPath).containsExactly("architecture.txt");
        assertThat(txt.getMetadata()).containsEntry("parserId", "txt-parser-v1");

        assertThat(digitalPdf.isOcrSuggested()).isFalse();
        assertThat(digitalPdf.getFullText()).contains("Hybrid retrieval combines lexical and dense search.");
        assertThat(digitalPdf.getMetadata())
                .containsEntry("parserId", "pdf-parser-v1")
                .containsEntry("pageCount", 1)
                .containsEntry("imageCount", 0);

        assertThat(docx.isOcrSuggested()).isFalse();
        assertThat(docx.getFullText()).contains("Documented playbook for enterprise onboarding.");
        assertThat(docx.getMetadata())
                .containsEntry("parserId", "office-parser-v2")
                .containsEntry("officeFormat", "docx")
                .containsEntry("imageCount", 0);

        assertThat(doc.isOcrSuggested()).isFalse();
        assertThat(doc.getFullText()).contains("Der Aaa Satz.", "The Aaa phrase.");
        assertThat(doc.getMetadata())
                .containsEntry("parserId", "office-parser-v2")
                .containsEntry("officeFormat", "doc")
                .containsEntry("imageCount", 0);

        assertThat(csv.getSections()).hasSize(2);
        assertThat(csv.getSections().getFirst().getContent()).contains("name: Alice", "team: platform");
        assertThat(csv.getMetadata()).containsEntry("parserId", "csv-parser-v1").containsEntry("rowCount", 2);

        assertThat(scannedPdf.isOcrSuggested()).isTrue();
        assertThat(scannedPdf.getFullText()).contains("Recovered OCR text for scanned control evidence.");
        assertThat(scannedPdf.getMetadata())
                .containsEntry("parserId", "pdf-parser-v1")
                .containsEntry("ocrApplied", true)
                .containsEntry("ocrProvider", "golden-ocr");
        assertThat(scannedPdf.getSections()).anySatisfy(section -> assertThat(section.getMetadata()).containsEntry("ocrConfidence", 0.97d));
    }

    private Path createTxt() throws Exception {
        Path txt = Files.createTempFile("golden-", ".txt");
        Files.writeString(txt, "Enterprise RAG platform architecture and retrieval controls.");
        return txt;
    }

    private Path createDigitalPdf() throws Exception {
        Path pdf = Files.createTempFile("golden-digital-", ".pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.beginText();
                contentStream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                contentStream.newLineAtOffset(72, 720);
                contentStream.showText("Hybrid retrieval combines lexical and dense search.");
                contentStream.endText();
            }
            document.save(pdf.toFile());
        }
        return pdf;
    }

    private Path createScannedPdf() throws Exception {
        Path pdf = Files.createTempFile("golden-scanned-", ".pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            BufferedImage image = sampleImage();
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                contentStream.drawImage(LosslessFactory.createFromImage(document, image), 72, 500, 160, 60);
            }
            document.save(pdf.toFile());
        }
        return pdf;
    }

    private Path createDocx() throws Exception {
        Path docx = Files.createTempFile("golden-", ".docx");
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFRun run = document.createParagraph().createRun();
            run.setText("Documented playbook for enterprise onboarding.");
            try (var outputStream = Files.newOutputStream(docx)) {
                document.write(outputStream);
            }
        }
        return docx;
    }

    private Path createDoc() throws Exception {
        Path doc = Files.createTempFile("golden-", ".doc");
        try (InputStream inputStream = getClass().getResourceAsStream("/fixtures/Bug47742.doc")) {
            assertThat(inputStream).as("binary .doc fixture").isNotNull();
            Files.write(doc, inputStream.readAllBytes());
        }
        return doc;
    }

    private Path createCsv() throws Exception {
        Path csv = Files.createTempFile("golden-", ".csv");
        Files.writeString(csv, "name,team\nAlice,platform\nBob,retrieval\n");
        return csv;
    }

    private BufferedImage sampleImage() {
        BufferedImage image = new BufferedImage(120, 40, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                image.setRGB(x, y, Color.WHITE.getRGB());
            }
        }
        return image;
    }

    private static final class GoldenOcrExtractor implements OcrExtractor {

        @Override
        public String providerId() {
            return "golden-ocr";
        }

        @Override
        public boolean supports(String mimeType, String fileName) {
            return true;
        }

        @Override
        public ParsedDocument enrich(Path path, ParsedDocument parsedDocument) {
            return ParsedDocument.builder()
                    .fileName(parsedDocument.getFileName())
                    .mimeType(parsedDocument.getMimeType())
                    .languageCode("en")
                    .pageCount(parsedDocument.getPageCount())
                    .ocrSuggested(parsedDocument.isOcrSuggested())
                    .fullText("Recovered OCR text for scanned control evidence.")
                    .sections(List.of(ParsedSection.builder()
                            .sectionTitle(parsedDocument.getFileName())
                            .sectionPath(parsedDocument.getFileName())
                            .contentKind("PROSE")
                            .content("Recovered OCR text for scanned control evidence.")
                            .metadata(Map.of(
                                    "parserId", "pdf-parser-v1",
                                    "ocrConfidence", 0.97d,
                                    "ocrSourceKind", "SCANNED_PAGE"))
                            .build()))
                    .metadata(Map.of(
                            "parserId", "pdf-parser-v1",
                            "ocrApplied", true,
                            "ocrProvider", providerId(),
                            "ocrSourceKind", "SCANNED_PAGE"))
                    .build();
        }
    }
}
