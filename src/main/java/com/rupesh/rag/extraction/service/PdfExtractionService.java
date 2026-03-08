package com.rupesh.rag.extraction.service;

import com.rupesh.rag.extraction.model.ExtractedDocument;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class PdfExtractionService
        implements ExtractionService {

    @Override
    public boolean supports(String mimeType) {

        return "application/pdf"
                .equalsIgnoreCase(mimeType);
    }

    @Override
    public ExtractedDocument extract(
            MultipartFile file
    ) {

        try (
                PDDocument document =
                        Loader.loadPDF(
                                file.getBytes()
                        )
        ) {

            PDFTextStripper stripper =
                    new PDFTextStripper();

            String content =
                    stripper.getText(document);

            return ExtractedDocument.builder()
                    .fileName(file.getOriginalFilename())
                    .content(content)
                    .pageCount(document.getNumberOfPages())
                    .mimeType(file.getContentType())
                    .build();

        } catch (Exception e) {

            throw new RuntimeException(
                    "Failed to extract PDF",
                    e
            );
        }
    }
}