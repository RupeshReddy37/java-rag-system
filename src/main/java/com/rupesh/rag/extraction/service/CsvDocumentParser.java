package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.common.exception.InvalidFileException;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

@Component
public class CsvDocumentParser implements com.rupesh.rag.extraction.spi.DocumentParser {

    private final EnterpriseRagProperties properties;

    public CsvDocumentParser() {
        this(new EnterpriseRagProperties());
    }

    @Autowired
    public CsvDocumentParser(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean supports(String mimeType, String fileName) {
        return "text/csv".equalsIgnoreCase(mimeType)
                || (fileName != null && fileName.toLowerCase().endsWith(".csv"));
    }

    @Override
    public ParsedDocument parse(Path path, String originalFileName, String detectedMimeType) throws IOException {
        StringBuilder fullText = new StringBuilder();
        List<ParsedSection> sections = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            Iterable<CSVRecord> records = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(reader);
            int rowNumber = 1;
            for (CSVRecord record : records) {
                if (rowNumber > properties.getIngestion().getMaxCsvRows()) {
                    throw new InvalidFileException("CSV exceeds the configured row limit");
                }
                Map<String, Object> rowMeta = new LinkedHashMap<>();
                StringBuilder rowText = new StringBuilder();
                record.toMap().forEach((key, value) -> {
                    rowMeta.put(key, value);
                    rowText.append(key).append(": ").append(value).append('\n');
                });
                String content = rowText.toString().trim();
                if (!content.isBlank()) {
                    sections.add(ParsedSection.builder()
                            .sectionTitle("row-" + rowNumber)
                            .sectionPath(originalFileName + " > row-" + rowNumber)
                            .contentKind("TABLE")
                            .content(content)
                            .metadata(rowMeta)
                            .build());
                    fullText.append(content).append("\n\n");
                    if (fullText.length() > properties.getIngestion().getMaxExtractedCharacters()) {
                        throw new InvalidFileException("CSV extracted text exceeds the configured character limit");
                    }
                }
                rowNumber++;
            }
        }
        return ParsedDocument.builder()
                .fileName(originalFileName)
                .mimeType(detectedMimeType)
                .languageCode("und")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText(fullText.toString().trim())
                .sections(sections)
                .metadata(Map.of("parserId", parserId(), "rowCount", sections.size()))
                .build();
    }

    @Override
    public String parserId() {
        return "csv-parser-v1";
    }
}
