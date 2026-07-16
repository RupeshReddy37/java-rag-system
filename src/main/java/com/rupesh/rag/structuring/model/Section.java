package com.rupesh.rag.structuring.model;

import lombok.Getter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
public class Section {

    private final String title;
    private final List<Section> subsections = new ArrayList<>();
    private final StringBuilder content = new StringBuilder();
    private final int level;
    private final SectionType type;
    private final Map<String, String> retrievalMetadata = new LinkedHashMap<>();

    public Section(String title, int level, SectionType type) {
        this.title = title;
        this.level = level;
        this.type = type;
        retrievalMetadata.put("sectionType", type.name());
        retrievalMetadata.put("headingLevel", String.valueOf(level));
    }

    public void setSectionPath(String path) {
        retrievalMetadata.put("sectionPath", path);
    }

    public void appendContent(String line) {
        if (!content.isEmpty()) {
            content.append('\n');
        }
        content.append(line);
    }

    public String getContentText() {
        return content.toString().trim();
    }
}
