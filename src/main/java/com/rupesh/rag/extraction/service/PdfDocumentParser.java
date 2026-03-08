package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

@Component
public class PdfDocumentParser extends AbstractTikaParser {

    @Override
    public boolean supports(String mimeType, String fileName) {
        return "application/pdf".equalsIgnoreCase(mimeType)
                || (fileName != null && fileName.toLowerCase().endsWith(".pdf"));
    }

    @Override
    public ParsedDocument parse(Path path, String originalFileName, String detectedMimeType) throws IOException {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            int imageCount = countImages(document);
            int pageCount = document.getNumberOfPages();
            double textDensity = pageCount == 0 ? 0.0d : (text == null ? 0.0d : text.trim().length() / (double) pageCount);
            boolean ocrSuggested = text == null || text.trim().length() < 40 || imageCount > 0;
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("parserId", parserId());
            metadata.put("pageCount", pageCount);
            metadata.put("imageCount", imageCount);
            metadata.put("textDensity", textDensity);
            return singleSectionDocument(
                    parserId(),
                    originalFileName,
                    detectedMimeType,
                    text,
                    pageCount,
                    ocrSuggested,
                    metadata);
        }
    }

    @Override
    public String parserId() {
        return "pdf-parser-v1";
    }

    private int countImages(PDDocument document) throws IOException {
        int imageCount = 0;
        for (PDPage page : document.getPages()) {
            PDResources resources = page.getResources();
            if (resources == null) {
                continue;
            }
            for (COSName objectName : resources.getXObjectNames()) {
                PDXObject xObject = resources.getXObject(objectName);
                if (xObject instanceof PDImageXObject) {
                    imageCount++;
                }
            }
        }
        return imageCount;
    }
}
