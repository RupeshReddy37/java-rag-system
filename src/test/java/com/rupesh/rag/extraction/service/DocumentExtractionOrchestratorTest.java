package com.rupesh.rag.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rupesh.rag.extraction.model.ParsedDocument;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class DocumentExtractionOrchestratorTest {

    @Test
    void extractDelegatesToParserRouterAndUsesEnrichedResult() throws Exception {
        ParserRouter parserRouter = mock(ParserRouter.class);
        DocumentExtractionOrchestrator orchestrator = new DocumentExtractionOrchestrator(parserRouter);
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "report.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "base".getBytes(StandardCharsets.UTF_8));

        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("report.docx")
                .mimeType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                .pageCount(1)
                .fullText("base text")
                .build();
        ParsedDocument enriched = ParsedDocument.builder()
                .fileName("report.docx")
                .mimeType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                .pageCount(2)
                .fullText("base text plus ocr")
                .build();

        when(parserRouter.parse(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("report.docx"), org.mockito.ArgumentMatchers.eq(file.getContentType())))
                .thenReturn(parsed);
        when(parserRouter.runOcr(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("report.docx"), org.mockito.ArgumentMatchers.eq(file.getContentType()), org.mockito.ArgumentMatchers.same(parsed)))
                .thenReturn(enriched);

        var extracted = orchestrator.extract(file);

        assertThat(extracted.getFileName()).isEqualTo("report.docx");
        assertThat(extracted.getMimeType()).isEqualTo(file.getContentType());
        assertThat(extracted.getPageCount()).isEqualTo(2);
        assertThat(extracted.getContent()).isEqualTo("base text plus ocr");
        verify(parserRouter).parse(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("report.docx"), org.mockito.ArgumentMatchers.eq(file.getContentType()));
        verify(parserRouter).runOcr(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("report.docx"), org.mockito.ArgumentMatchers.eq(file.getContentType()), org.mockito.ArgumentMatchers.same(parsed));
    }

    @Test
    void extractHandlesFilesWithoutOriginalExtension() throws Exception {
        ParserRouter parserRouter = mock(ParserRouter.class);
        DocumentExtractionOrchestrator orchestrator = new DocumentExtractionOrchestrator(parserRouter);
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "report",
                "text/plain",
                "hello".getBytes(StandardCharsets.UTF_8));
        ParsedDocument parsed = ParsedDocument.builder()
                .fileName("report")
                .mimeType("text/plain")
                .pageCount(1)
                .fullText("hello")
                .build();

        when(parserRouter.parse(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("report"), org.mockito.ArgumentMatchers.eq("text/plain")))
                .thenReturn(parsed);
        when(parserRouter.runOcr(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("report"), org.mockito.ArgumentMatchers.eq("text/plain"), org.mockito.ArgumentMatchers.same(parsed)))
                .thenReturn(parsed);

        var extracted = orchestrator.extract(file);

        assertThat(extracted.getContent()).isEqualTo("hello");
        assertThat(extracted.getPageCount()).isEqualTo(1);
    }
}
