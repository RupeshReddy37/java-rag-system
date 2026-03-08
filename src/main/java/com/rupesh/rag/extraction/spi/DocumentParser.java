package com.rupesh.rag.extraction.spi;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.io.IOException;
import java.nio.file.Path;

public interface DocumentParser {

    boolean supports(String mimeType, String fileName);

    ParsedDocument parse(Path path, String originalFileName, String detectedMimeType) throws IOException;

    String parserId();
}
