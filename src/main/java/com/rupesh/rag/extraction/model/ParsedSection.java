package com.rupesh.rag.extraction.model;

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
public class ParsedSection {

    private String sectionTitle;
    private String subsectionTitle;
    private String sectionPath;
    private Integer pageNumber;
    private String contentKind;
    private String content;
    private Map<String, Object> metadata;
}
