package com.rupesh.rag.document.service;

import com.rupesh.rag.document.entity.DocumentEntity;
import lombok.Builder;
import lombok.Getter;
import lombok.Singular;

import java.util.List;

@Getter
@Builder
public class UploadResult {

    @Singular
    private final List<DocumentEntity> uploadedDocuments;

    @Singular("duplicateFileName")
    private final List<String> duplicateFileNames;
}
