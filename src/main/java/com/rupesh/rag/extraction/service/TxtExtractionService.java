package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ExtractedDocument;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@Service
public class TxtExtractionService
        implements ExtractionService {

    @Override
    public boolean supports(String mimeType) {

        return "text/plain"
                .equalsIgnoreCase(mimeType);
    }

    @Override
    public ExtractedDocument extract(
            MultipartFile file) {
        try {

            String content = new String(
                    file.getBytes(),
                    StandardCharsets.UTF_8);

            return ExtractedDocument.builder()
                    .fileName(file.getOriginalFilename())
                    .content(content)
                    .pageCount(1)
                    .mimeType(file.getContentType())
                    .build();

        } catch (Exception e) {

            throw new RuntimeException(
                    "Failed to extract TXT",
                    e);
        }
    }
}