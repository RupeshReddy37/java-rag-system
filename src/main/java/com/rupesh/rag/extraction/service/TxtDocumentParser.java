package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class TxtDocumentParser extends AbstractTikaParser {

    @Override
    public boolean supports(String mimeType, String fileName) {
        return "text/plain".equalsIgnoreCase(mimeType)
                || (fileName != null && fileName.toLowerCase().endsWith(".txt"));
    }

    @Override
    public ParsedDocument parse(Path path, String originalFileName, String detectedMimeType) throws IOException {
        return singleSectionDocument(
                parserId(),
                originalFileName,
                detectedMimeType,
                Files.readString(path, StandardCharsets.UTF_8),
                1,
                false,
                Map.of("parserId", parserId()));
    }

    @Override
    public String parserId() {
        return "txt-parser-v1";
    }
}
