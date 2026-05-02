package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.extraction.spi.OcrExtractor;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.model.PicturesTable;
import org.apache.poi.hwpf.usermodel.Picture;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;

@Component
public class TesseractCliOcrExtractor implements OcrExtractor {

    private final EnterpriseRagProperties properties;

    public TesseractCliOcrExtractor(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @Override
    public String providerId() {
        return "tesseract";
    }

    @Override
    public boolean supports(String mimeType, String fileName) {
        return "application/pdf".equalsIgnoreCase(mimeType)
                || "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equalsIgnoreCase(mimeType)
                || "application/msword".equalsIgnoreCase(mimeType)
                || (mimeType != null && mimeType.toLowerCase().startsWith("image/"))
                || (fileName != null && (
                        fileName.toLowerCase().endsWith(".pdf")
                                || fileName.toLowerCase().endsWith(".docx")
                                || fileName.toLowerCase().endsWith(".doc")));
    }

    @Override
    public ParsedDocument enrich(Path path, ParsedDocument parsedDocument) throws IOException {
        String mimeType = parsedDocument.getMimeType();
        if ("application/pdf".equalsIgnoreCase(mimeType) || path.getFileName().toString().toLowerCase().endsWith(".pdf")) {
            return enrichPdf(path, parsedDocument);
        }
        if (isDocx(mimeType, path) || isDoc(mimeType, path)) {
            return enrichOfficeDocument(path, parsedDocument);
        }
        if (mimeType != null && mimeType.toLowerCase().startsWith("image/")) {
            return enrichImage(path, parsedDocument);
        }
        return parsedDocument;
    }

    private ParsedDocument enrichPdf(Path path, ParsedDocument parsedDocument) throws IOException {
        List<OcrPageResult> ocrPages = extractPdfPages(path);
        return merge(parsedDocument, ocrPages, "PDF_PAGE_IMAGE");
    }

    private ParsedDocument enrichImage(Path path, ParsedDocument parsedDocument) throws IOException {
        String text = runTesseract(path, 1);
        List<OcrPageResult> pageResults = List.of(new OcrPageResult(1, text, -1.0d, "IMAGE"));
        return merge(parsedDocument, pageResults, "IMAGE");
    }

    private ParsedDocument enrichOfficeDocument(Path path, ParsedDocument parsedDocument) throws IOException {
        List<OcrPageResult> officeImageResults = extractOfficeImages(path, parsedDocument.getMimeType());
        return merge(parsedDocument, officeImageResults, "OFFICE_EMBEDDED_IMAGE");
    }

    protected List<OcrPageResult> extractPdfPages(Path path) throws IOException {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            PDFRenderer renderer = new PDFRenderer(document);
            List<OcrPageResult> results = new ArrayList<>();
            int pageLimit = Math.min(document.getNumberOfPages(), properties.getIngestion().getMaxPages());
            for (int pageIndex = 0; pageIndex < pageLimit; pageIndex++) {
                BufferedImage image = renderer.renderImageWithDPI(pageIndex, properties.getOcr().getRenderDpi(), ImageType.RGB);
                results.add(ocrPageImage(image, pageIndex + 1));
            }
            return results;
        }
    }

    protected OcrPageResult ocrPageImage(BufferedImage image, int pageNumber) throws IOException {
        Path tempImage = Files.createTempFile("ocr-page-" + pageNumber + "-", ".png");
        try {
            ImageIO.write(image, "png", tempImage.toFile());
            String text = runTesseract(tempImage, pageNumber);
            return new OcrPageResult(pageNumber, text, -1.0d, "PDF_PAGE_IMAGE");
        } finally {
            Files.deleteIfExists(tempImage);
        }
    }

    protected List<OcrPageResult> extractOfficeImages(Path path, String mimeType) throws IOException {
        if (isDocx(mimeType, path)) {
            return extractDocxImages(path);
        }
        if (isDoc(mimeType, path)) {
            return extractDocImages(path);
        }
        return List.of();
    }

    protected List<OcrPageResult> extractDocxImages(Path path) throws IOException {
        try (InputStream inputStream = Files.newInputStream(path);
             XWPFDocument document = new XWPFDocument(inputStream)) {
            List<OcrPageResult> results = new ArrayList<>();
            int imageIndex = 1;
            for (XWPFPictureData picture : document.getAllPictures()) {
                results.add(ocrImageBytes(
                        picture.getData(),
                        extensionOrDefault(picture.suggestFileExtension()),
                        imageIndex,
                        "DOCX_EMBEDDED_IMAGE"));
                imageIndex++;
            }
            return results;
        }
    }

    protected List<OcrPageResult> extractDocImages(Path path) throws IOException {
        try (InputStream inputStream = Files.newInputStream(path);
             HWPFDocument document = new HWPFDocument(inputStream)) {
            PicturesTable picturesTable = document.getPicturesTable();
            if (picturesTable == null) {
                return List.of();
            }
            List<Picture> pictures = picturesTable.getAllPictures();
            if (pictures == null || pictures.isEmpty()) {
                return List.of();
            }
            List<OcrPageResult> results = new ArrayList<>();
            int imageIndex = 1;
            for (Picture picture : pictures) {
                results.add(ocrImageBytes(
                        picture.getContent(),
                        extensionOrDefault(picture.suggestFileExtension()),
                        imageIndex,
                        "DOC_EMBEDDED_IMAGE"));
                imageIndex++;
            }
            return results;
        }
    }

    protected OcrPageResult ocrImageBytes(byte[] imageBytes, String extension, int ordinal, String sourceKind) throws IOException {
        Path tempImage = Files.createTempFile("ocr-office-image-" + ordinal + "-", "." + extensionOrDefault(extension));
        try {
            Files.write(tempImage, imageBytes);
            String text = runTesseract(tempImage, ordinal);
            return new OcrPageResult(ordinal, text, -1.0d, sourceKind);
        } finally {
            Files.deleteIfExists(tempImage);
        }
    }

    protected String runTesseract(Path imagePath, int pageNumber) throws IOException {
        Path outputBase = Files.createTempFile("ocr-output-" + pageNumber + "-", "");
        Files.deleteIfExists(outputBase);
        List<String> command = List.of(
                properties.getOcr().getCommand(),
                imagePath.toAbsolutePath().toString(),
                outputBase.toAbsolutePath().toString(),
                "-l",
                properties.getOcr().getLanguage(),
                "--psm",
                Integer.toString(properties.getOcr().getPageSegmentationMode()));

        Process process;
        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
        } catch (IOException ex) {
            throw new IOException("Failed to start OCR command '" + properties.getOcr().getCommand() + "'", ex);
        }

        boolean finished;
        try {
            finished = process.waitFor(properties.getOcr().getTimeoutSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for OCR command", ex);
        }
        if (!finished) {
            process.destroyForcibly();
            throw new IOException("OCR command timed out after " + properties.getOcr().getTimeoutSeconds() + " seconds");
        }
        if (process.exitValue() != 0) {
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            throw new IOException("OCR command failed with exit code " + process.exitValue() + ": " + output);
        }

        Path outputFile = Path.of(outputBase.toAbsolutePath() + ".txt");
        if (!Files.exists(outputFile)) {
            throw new IOException("OCR command completed without producing output text");
        }
        try {
            return Files.readString(outputFile, StandardCharsets.UTF_8).trim();
        } finally {
            Files.deleteIfExists(outputFile);
        }
    }

    private ParsedDocument merge(ParsedDocument parsedDocument, List<OcrPageResult> ocrPages, String sourceKind) {
        List<ParsedSection> existingSections = parsedDocument.getSections() == null
                ? new ArrayList<>()
                : new ArrayList<>(parsedDocument.getSections());
        StringBuilder ocrText = new StringBuilder();
        int nonBlankPages = 0;
        for (OcrPageResult page : ocrPages) {
            if (page.text() == null || page.text().isBlank()) {
                continue;
            }
            nonBlankPages++;
            if (ocrText.length() > 0) {
                ocrText.append("\n\n");
            }
            ocrText.append(page.text().trim());
            Map<String, Object> sectionMetadata = new LinkedHashMap<>();
            sectionMetadata.put("ocrProvider", providerId());
            sectionMetadata.put("ocrConfidence", page.confidence());
            sectionMetadata.put("ocrSourceKind", page.sourceKind());
            existingSections.add(ParsedSection.builder()
                    .sectionTitle("ocr-page-" + page.pageNumber())
                    .sectionPath(parsedDocument.getFileName() + " > OCR > page-" + page.pageNumber())
                    .pageNumber(page.pageNumber())
                    .contentKind("OCR_TEXT")
                    .content(page.text().trim())
                    .metadata(sectionMetadata)
                    .build());
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        if (parsedDocument.getMetadata() != null) {
            metadata.putAll(parsedDocument.getMetadata());
        }
        metadata.put("ocrApplied", true);
        metadata.put("ocrProvider", providerId());
        metadata.put("ocrLanguage", properties.getOcr().getLanguage());
        metadata.put("ocrPageCount", ocrPages.size());
        metadata.put("ocrNonBlankPageCount", nonBlankPages);
        metadata.put("ocrDurationHint", Duration.ofSeconds((long) ocrPages.size() * properties.getOcr().getTimeoutSeconds()).toString());
        metadata.put("ocrSourceKind", sourceKind);

        String mergedFullText = mergeText(parsedDocument.getFullText(), ocrText.toString());

        return ParsedDocument.builder()
                .fileName(parsedDocument.getFileName())
                .mimeType(parsedDocument.getMimeType())
                .languageCode(parsedDocument.getLanguageCode())
                .pageCount(parsedDocument.getPageCount())
                .ocrSuggested(false)
                .fullText(mergedFullText)
                .sections(existingSections)
                .metadata(metadata)
                .build();
    }

    private String mergeText(String original, String ocrText) {
        String base = original == null ? "" : original.trim();
        String ocr = ocrText == null ? "" : ocrText.trim();
        if (base.isBlank()) {
            return ocr;
        }
        if (ocr.isBlank()) {
            return base;
        }
        return base + "\n\n" + ocr;
    }

    protected record OcrPageResult(int pageNumber, String text, double confidence, String sourceKind) {
    }

    private boolean isDocx(String mimeType, Path path) {
        return "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equalsIgnoreCase(mimeType)
                || path.getFileName().toString().toLowerCase().endsWith(".docx");
    }

    private boolean isDoc(String mimeType, Path path) {
        return "application/msword".equalsIgnoreCase(mimeType)
                || path.getFileName().toString().toLowerCase().endsWith(".doc");
    }

    private String extensionOrDefault(String extension) {
        if (extension == null || extension.isBlank()) {
            return "png";
        }
        return extension.startsWith(".") ? extension.substring(1) : extension;
    }
}
