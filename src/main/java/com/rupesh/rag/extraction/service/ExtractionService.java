package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ExtractedDocument;
import org.springframework.web.multipart.MultipartFile;

public interface ExtractionService {

    boolean supports(String mimeType);

    ExtractedDocument extract(MultipartFile file);
}