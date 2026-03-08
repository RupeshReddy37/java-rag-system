package com.rupesh.rag.extraction.model;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParsedDocument {

    private String fileName;
    private String mimeType;
    private String languageCode;
    private int pageCount;
    private boolean ocrSuggested;
    private String fullText;
    private List<ParsedSection> sections;
    private Map<String, Object> metadata;
}
