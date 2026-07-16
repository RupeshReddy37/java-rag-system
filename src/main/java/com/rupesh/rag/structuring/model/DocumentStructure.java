package com.rupesh.rag.structuring.model;

import lombok.Builder;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Builder
public class DocumentStructure {

    private final String title;
    @Builder.Default
    private final List<Section> sections = new ArrayList<>();
    @Builder.Default
    private final List<String> paragraphs = new ArrayList<>();
    @Builder.Default
    private final List<SectionContent> structuredBlocks = new ArrayList<>();
}
