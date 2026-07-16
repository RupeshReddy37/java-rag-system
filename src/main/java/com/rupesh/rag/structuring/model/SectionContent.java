package com.rupesh.rag.structuring.model;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class SectionContent {

    private final String sectionTitle;
    private final String subsectionTitle;
    private final String content;
    private final Integer pageNumber;
    private final SectionType sectionType;
    private final String contentKind;
    private final String sectionPath;
}
