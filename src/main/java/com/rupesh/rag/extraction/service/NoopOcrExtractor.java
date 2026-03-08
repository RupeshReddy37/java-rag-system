package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.spi.OcrExtractor;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.stereotype.Component;

@Component
public class NoopOcrExtractor implements OcrExtractor {

    @Override
    public String providerId() {
        return "noop";
    }

    @Override
    public boolean supports(String mimeType, String fileName) {
        return true;
    }

    @Override
    public ParsedDocument enrich(Path path, ParsedDocument parsedDocument) throws IOException {
        return parsedDocument;
    }
}
