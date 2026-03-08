package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.model.PicturesTable;
import org.apache.poi.hwpf.usermodel.Picture;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.stereotype.Component;

@Component
public class DocxDocumentParser extends AbstractTikaParser {

    @Override
    public boolean supports(String mimeType, String fileName) {
        return "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equalsIgnoreCase(mimeType)
                || "application/msword".equalsIgnoreCase(mimeType)
                || (fileName != null && (fileName.toLowerCase().endsWith(".docx") || fileName.toLowerCase().endsWith(".doc")));
    }

    @Override
    public ParsedDocument parse(Path path, String originalFileName, String detectedMimeType) throws IOException {
        try (InputStream inputStream = Files.newInputStream(path)) {
            BodyContentHandler handler = new BodyContentHandler(-1);
            Metadata metadata = new Metadata();
            metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, originalFileName);
            new AutoDetectParser().parse(inputStream, handler, metadata, new ParseContext());

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("parserId", parserId());
            details.put("detectedContentType", metadata.get(Metadata.CONTENT_TYPE));
            int imageCount = countEmbeddedImages(path, originalFileName, detectedMimeType);
            details.put("imageCount", imageCount);
            details.put("officeFormat", officeFormat(originalFileName, detectedMimeType));
            if (metadata.get(TikaCoreProperties.CREATOR) != null) {
                details.put("author", metadata.get(TikaCoreProperties.CREATOR));
            }
            String extractedText = handler.toString();
            boolean ocrSuggested = extractedText == null || extractedText.trim().isBlank() || imageCount > 0;

            return singleSectionDocument(
                    parserId(),
                    originalFileName,
                    detectedMimeType,
                    extractedText,
                    1,
                    ocrSuggested,
                    details);
        } catch (Exception ex) {
            throw new IOException("Failed to parse office document " + originalFileName, ex);
        }
    }

    @Override
    public String parserId() {
        return "office-parser-v2";
    }

    private int countEmbeddedImages(Path path, String originalFileName, String detectedMimeType) throws IOException {
        if (isDocx(originalFileName, detectedMimeType)) {
            try (InputStream inputStream = Files.newInputStream(path);
                 XWPFDocument document = new XWPFDocument(inputStream)) {
                return document.getAllPictures().size();
            }
        }
        if (isDoc(originalFileName, detectedMimeType)) {
            try (InputStream inputStream = Files.newInputStream(path);
                 HWPFDocument document = new HWPFDocument(inputStream)) {
                PicturesTable picturesTable = document.getPicturesTable();
                if (picturesTable == null) {
                    return 0;
                }
                java.util.List<Picture> pictures = picturesTable.getAllPictures();
                return pictures == null ? 0 : pictures.size();
            }
        }
        return 0;
    }

    private String officeFormat(String originalFileName, String detectedMimeType) {
        if (isDocx(originalFileName, detectedMimeType)) {
            return "docx";
        }
        if (isDoc(originalFileName, detectedMimeType)) {
            return "doc";
        }
        return "office";
    }

    private boolean isDocx(String originalFileName, String detectedMimeType) {
        return "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equalsIgnoreCase(detectedMimeType)
                || (originalFileName != null && originalFileName.toLowerCase().endsWith(".docx"));
    }

    private boolean isDoc(String originalFileName, String detectedMimeType) {
        return "application/msword".equalsIgnoreCase(detectedMimeType)
                || (originalFileName != null && originalFileName.toLowerCase().endsWith(".doc"));
    }
}
