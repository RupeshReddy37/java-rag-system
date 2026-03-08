package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.spi.DocumentParser;
import com.rupesh.rag.extraction.spi.OcrExtractor;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;

@Service
public class ParserRouter {

    private final List<DocumentParser> parsers;
    private final OcrExtractor ocrExtractor;
    private final EnterpriseRagProperties properties;
    private final Tika tika = new Tika();

    public ParserRouter(List<DocumentParser> parsers, List<OcrExtractor> ocrExtractors, EnterpriseRagProperties properties) {
        this.parsers = parsers;
        this.properties = properties;
        this.ocrExtractor = ocrExtractors.stream()
                .filter(extractor -> extractor.providerId().equalsIgnoreCase(properties.getOcr().getProvider()))
                .findFirst()
                .orElseGet(NoopOcrExtractor::new);
    }

    public ParsedDocument parse(Path path, String fileName, String providedMimeType) throws IOException {
        String detectedMimeType = providedMimeType;
        if (detectedMimeType == null || detectedMimeType.isBlank()) {
            detectedMimeType = tika.detect(path);
        }
        final String finalMimeType = detectedMimeType;
        final String finalFileName = fileName;

        DocumentParser parser = parsers.stream()
                .filter(candidate -> candidate.supports(finalMimeType, finalFileName))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No parser registered for " + finalMimeType + " file " + finalFileName));

        return parser.parse(path, finalFileName, finalMimeType);
    }

    public boolean shouldRunOcr(ParsedDocument parsedDocument) {
        return parsedDocument != null
                && parsedDocument.isOcrSuggested()
                && properties.getFeatures().isEnableOcr()
                && properties.getOcr().isEnabled();
    }

    public ParsedDocument runOcr(Path path, String fileName, String mimeType, ParsedDocument parsedDocument) throws IOException {
        if (!shouldRunOcr(parsedDocument)) {
            return parsedDocument;
        }
        if (!ocrExtractor.supports(mimeType, fileName)) {
            return parsedDocument;
        }
        return ocrExtractor.enrich(path, parsedDocument);
    }
}
