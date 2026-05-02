package com.rupesh.rag.extraction.service;

import com.rupesh.rag.common.exception.InvalidFileException;
import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.spi.DocumentParser;
import com.rupesh.rag.extraction.spi.MalwareScanner;
import com.rupesh.rag.extraction.spi.OcrExtractor;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import jakarta.annotation.PreDestroy;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ParserRouter {

    private final List<DocumentParser> parsers;
    private final OcrExtractor ocrExtractor;
    private final MalwareScanner malwareScanner;
    private final EnterpriseRagProperties properties;
    private final Tika tika = new Tika();
    private final ExecutorService extractionExecutor = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("bounded-extraction-", 0).factory());

    @Autowired
    public ParserRouter(
            List<DocumentParser> parsers,
            List<OcrExtractor> ocrExtractors,
            List<MalwareScanner> malwareScanners,
            EnterpriseRagProperties properties) {
        this.parsers = parsers;
        this.properties = properties;
        this.ocrExtractor = ocrExtractors.stream()
                .filter(extractor -> extractor.providerId().equalsIgnoreCase(properties.getOcr().getProvider()))
                .findFirst()
                .orElseGet(NoopOcrExtractor::new);
        String scannerProvider = properties.getIngestion().isAntivirusEnabled() ? "clamav" : "noop";
        this.malwareScanner = malwareScanners.stream()
                .filter(scanner -> scanner.providerId().equalsIgnoreCase(scannerProvider))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No malware scanner registered for " + scannerProvider));
    }

    public ParserRouter(
            List<DocumentParser> parsers,
            List<OcrExtractor> ocrExtractors,
            EnterpriseRagProperties properties) {
        this(parsers, ocrExtractors, List.of(new NoopMalwareScanner()), properties);
    }

    public ParsedDocument parse(Path path, String fileName, String providedMimeType) throws IOException {
        long fileSize = Files.size(path);
        if (fileSize > properties.getIngestion().getMaxFileBytes()) {
            throw new InvalidFileException("File exceeds the configured extraction size limit");
        }
        malwareScanner.scan(path);

        String detectedMimeType = tika.detect(path);
        if (!properties.getIngestion().getAllowedMimeTypes().contains(detectedMimeType.toLowerCase())) {
            throw new InvalidFileException("Unsupported detected MIME type: " + detectedMimeType);
        }
        final String finalMimeType = detectedMimeType;
        final String finalFileName = fileName;

        DocumentParser parser = parsers.stream()
                .filter(candidate -> candidate.supports(finalMimeType, finalFileName))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No parser registered for " + finalMimeType + " file " + finalFileName));

        ParsedDocument parsed = executeBounded(
                () -> parser.parse(path, finalFileName, finalMimeType),
                "Document parsing");
        if (parsed.getPageCount() > properties.getIngestion().getMaxPages()) {
            throw new InvalidFileException("Document exceeds the configured page limit");
        }
        if (parsed.getFullText() != null
                && parsed.getFullText().length() > properties.getIngestion().getMaxExtractedCharacters()) {
            throw new InvalidFileException("Extracted text exceeds the configured character limit");
        }
        return parsed;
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
        return executeBounded(
                () -> ocrExtractor.enrich(path, parsedDocument),
                "Document OCR");
    }

    private ParsedDocument executeBounded(Callable<ParsedDocument> operation, String operationName) throws IOException {
        var future = extractionExecutor.submit(operation);
        try {
            return future.get(
                    Math.max(1, properties.getIngestion().getExtractionTimeoutSeconds()),
                    TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new InvalidFileException(operationName + " exceeded the configured time limit");
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException(operationName + " was interrupted", ex);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof IOException ioException) {
                throw ioException;
            }
            if (ex.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new IOException(operationName + " failed", ex.getCause());
        }
    }

    @PreDestroy
    void closeExtractionExecutor() {
        extractionExecutor.shutdownNow();
    }
}
