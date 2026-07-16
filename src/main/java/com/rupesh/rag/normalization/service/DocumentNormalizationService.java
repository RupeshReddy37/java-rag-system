package com.rupesh.rag.normalization.service;

import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class DocumentNormalizationService {

    public ParsedDocument normalize(ParsedDocument parsedDocument) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (parsedDocument.getMetadata() != null) {
            metadata.putAll(parsedDocument.getMetadata());
        }
        metadata.put("normalizerId", "enterprise-normalizer-v1");

        List<ParsedSection> normalizedSections = parsedDocument.getSections() == null
                ? List.of()
                : parsedDocument.getSections().stream()
                        .map(this::normalizeSection)
                        .toList();

        return ParsedDocument.builder()
                .fileName(parsedDocument.getFileName())
                .mimeType(parsedDocument.getMimeType())
                .languageCode(parsedDocument.getLanguageCode())
                .pageCount(parsedDocument.getPageCount())
                .ocrSuggested(parsedDocument.isOcrSuggested())
                .fullText(normalizeText(parsedDocument.getFullText()))
                .sections(normalizedSections)
                .metadata(metadata)
                .build();
    }

    private ParsedSection normalizeSection(ParsedSection section) {
        return ParsedSection.builder()
                .sectionTitle(normalizeText(section.getSectionTitle()))
                .subsectionTitle(normalizeText(section.getSubsectionTitle()))
                .sectionPath(normalizePath(section.getSectionPath()))
                .pageNumber(section.getPageNumber())
                .contentKind(section.getContentKind())
                .content(normalizeText(section.getContent()))
                .metadata(section.getMetadata())
                .build();
    }

    private String normalizePath(String value) {
        String normalized = normalizeText(value);
        if (normalized == null) {
            return null;
        }
        return normalized.replaceAll("\\s*>\\s*", " > ");
    }

    private String normalizeText(String value) {
        if (value == null) {
            return null;
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
                .replace('\u00A0', ' ')
                .replace("\r\n", "\n")
                .replace('\r', '\n');
        normalized = normalized.replaceAll("[\\t\\x0B\\f]+", " ");
        normalized = normalized.replaceAll("(?m)[ ]{2,}", " ");
        normalized = normalized.replaceAll("(?m)^[ ]+", "");
        normalized = normalized.replaceAll("(?m)[ ]+$", "");
        normalized = normalized.replaceAll("\n{3,}", "\n\n");
        return normalized.trim();
    }
}
