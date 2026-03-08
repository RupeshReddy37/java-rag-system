package com.rupesh.rag.extraction.spi;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.io.IOException;
import java.nio.file.Path;

public interface OcrExtractor {

    String providerId();

    boolean supports(String mimeType, String fileName);

    ParsedDocument enrich(Path path, ParsedDocument parsedDocument) throws IOException;
}
