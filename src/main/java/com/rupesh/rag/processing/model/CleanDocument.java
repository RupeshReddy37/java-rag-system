package com.rupesh.rag.processing.model;

import lombok.Builder;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Builder
public class CleanDocument {

    private final String fileName;
    private final String mimeType;
    private final String content;
    @Builder.Default
    private final List<String> headings = new ArrayList<>();
}
