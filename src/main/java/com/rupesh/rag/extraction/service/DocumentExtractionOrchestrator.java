package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ExtractedDocument;
import com.rupesh.rag.extraction.model.ParsedDocument;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class DocumentExtractionOrchestrator {

    private final ParserRouter parserRouter;

    public ExtractedDocument extract(MultipartFile file) {
        String mimeType = file.getContentType();
        String originalFileName = file.getOriginalFilename() == null ? "document.bin" : file.getOriginalFilename();
        String suffix = fileExtension(originalFileName);

        try {
            Path tempFile = Files.createTempFile("legacy-extract-", suffix);
            try {
                file.transferTo(tempFile.toFile());
                ParsedDocument parsed = parserRouter.parse(tempFile, originalFileName, mimeType);
                ParsedDocument enriched = parserRouter.runOcr(tempFile, originalFileName, mimeType, parsed);
                return ExtractedDocument.builder()
                        .fileName(enriched.getFileName())
                        .content(enriched.getFullText())
                        .pageCount(enriched.getPageCount())
                        .mimeType(enriched.getMimeType())
                        .build();
            } finally {
                Files.deleteIfExists(tempFile);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to extract document " + originalFileName, ex);
        }
    }

    private static String fileExtension(String fileName) {
        if (fileName == null) {
            return ".bin";
        }
        int extensionStart = fileName.lastIndexOf('.');
        if (extensionStart < 0 || extensionStart == fileName.length() - 1) {
            return ".bin";
        }
        return fileName.substring(extensionStart);
    }
}
