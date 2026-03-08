package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.extraction.spi.DocumentParser;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

abstract class AbstractTikaParser implements DocumentParser {

    protected ParsedDocument singleSectionDocument(
            String parserId,
            String fileName,
            String mimeType,
            String text,
            int pageCount,
            boolean ocrSuggested,
            Map<String, Object> metadata) {

        String normalized = text == null ? "" : text.trim();
        return ParsedDocument.builder()
                .fileName(fileName)
                .mimeType(mimeType)
                .pageCount(pageCount)
                .ocrSuggested(ocrSuggested)
                .fullText(normalized)
                .languageCode("und")
                .metadata(metadata)
                .sections(List.of(ParsedSection.builder()
                        .sectionTitle(fileName)
                        .sectionPath(fileName)
                        .contentKind("PROSE")
                        .content(normalized)
                        .metadata(Map.of("parserId", parserId))
                        .build()))
                .build();
    }

    @Override
    public abstract ParsedDocument parse(Path path, String originalFileName, String detectedMimeType) throws IOException;
}
