package com.rupesh.rag.extraction.model;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExtractedDocument {

    private String fileName;

    private String content;

    private Integer pageCount;

    private String mimeType;
}