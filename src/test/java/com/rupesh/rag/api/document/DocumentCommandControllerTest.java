package com.rupesh.rag.api.document;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rupesh.rag.api.document.dto.DocumentAcceptedResponse;
import com.rupesh.rag.ingestion.service.DocumentCommandService;
import com.rupesh.rag.ingestion.service.DocumentDeletionService;
import com.rupesh.rag.platform.service.IdempotencyService;
import com.rupesh.rag.platform.service.TenantRateLimitService;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DocumentCommandController.class)
@AutoConfigureMockMvc(addFilters = false)
class DocumentCommandControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DocumentCommandService documentCommandService;

    @MockitoBean
    private SecurityIdentityResolver securityIdentityResolver;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @MockitoBean
    private DocumentDeletionService documentDeletionService;

    @MockitoBean
    private TenantRateLimitService tenantRateLimitService;

    @Test
    void deleteArchivesDocumentAndReturnsAcceptedLocation() throws Exception {
        UUID documentId = UUID.randomUUID();
        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForDocuments(any(), eq("tenant-a"), any()))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "tester", true));

        mockMvc.perform(delete("/api/v1/documents/{documentId}", documentId)
                        .param("tenantId", "tenant-a"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/documents/" + documentId));

        org.mockito.Mockito.verify(documentDeletionService).requestDeletion(documentId, "tenant-a");
    }

    @Test
    void uploadReturnsAcceptedDocumentEnvelope() throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();

        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForDocuments(
                        any(),
                        eq("tenant-a"),
                        eq(List.of("tenant-a", "finance"))))
                .willReturn(new EnterprisePrincipalContext(
                        "tenant-a",
                        List.of("tenant-a", "finance"),
                        "tester",
                        true));
        org.mockito.BDDMockito.given(documentCommandService.upload(
                        any(),
                        eq("tenant-a"),
                        eq("file:///design.txt"),
                        eq("tenant-a,finance"),
                        eq("{\"author\":\"ceo\"}")))
                .willReturn(DocumentAcceptedResponse.builder()
                        .documentId(documentId)
                        .versionId(versionId)
                        .ingestionJobId(jobId)
                        .status("QUEUED")
                        .build());

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "design.txt",
                "text/plain",
                "Enterprise RAG platform design.".getBytes());

        mockMvc.perform(multipart("/api/documents")
                        .file(file)
                        .param("tenantId", "tenant-a")
                        .param("sourceUri", "file:///design.txt")
                        .param("accessTags", "tenant-a,finance,finance")
                        .param("metadataJson", "{\"author\":\"ceo\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.documentId").value(documentId.toString()))
                .andExpect(jsonPath("$.versionId").value(versionId.toString()))
                .andExpect(jsonPath("$.ingestionJobId").value(jobId.toString()))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(header().string("Location", "/api/v1/ingestion-jobs/" + jobId));
    }

    @Test
    void v1UploadAcceptsIdempotencyKeyAndReturnsCanonicalJobLocation() throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForDocuments(any(), eq(null), eq(List.of())))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "tester", true));
        org.mockito.BDDMockito.given(documentCommandService.upload(any(), eq("tenant-a"), eq(null), eq("tenant-a"), eq(null)))
                .willReturn(DocumentAcceptedResponse.builder()
                        .documentId(documentId)
                        .versionId(versionId)
                        .ingestionJobId(jobId)
                        .status("QUEUED")
                        .build());
        executeIdempotentAction();

        MockMultipartFile file = new MockMultipartFile("file", "design.txt", "text/plain", "design".getBytes());

        mockMvc.perform(multipart("/api/v1/documents")
                        .file(file)
                        .header("Idempotency-Key", "upload-123"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/ingestion-jobs/" + jobId))
                .andExpect(jsonPath("$.ingestionJobId").value(jobId.toString()));
    }

    @Test
    void v1ReindexReturnsAcceptedWithCanonicalJobLocation() throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForDocuments(any(), eq(null), eq(null)))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "tester", true));
        org.mockito.BDDMockito.given(documentCommandService.reindex(documentId, "tenant-a"))
                .willReturn(DocumentAcceptedResponse.builder()
                        .documentId(documentId)
                        .versionId(versionId)
                        .ingestionJobId(jobId)
                        .status("QUEUED")
                        .build());
        executeIdempotentAction();

        mockMvc.perform(post("/api/v1/documents/{documentId}/reindex", documentId)
                        .header("Idempotency-Key", "reindex-123"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/ingestion-jobs/" + jobId))
                .andExpect(jsonPath("$.documentId").value(documentId.toString()));
    }

    @Test
    void existingDocumentUsesCanonicalDocumentLocationWhenNoJobWasCreated() throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForDocuments(any(), eq(null), eq(List.of())))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "tester", true));
        org.mockito.BDDMockito.given(documentCommandService.upload(any(), eq("tenant-a"), eq(null), eq("tenant-a"), eq(null)))
                .willReturn(DocumentAcceptedResponse.builder()
                        .documentId(documentId)
                        .versionId(versionId)
                        .status("ALREADY_EXISTS")
                        .build());

        MockMultipartFile file = new MockMultipartFile("file", "design.txt", "text/plain", "design".getBytes());

        mockMvc.perform(multipart("/api/v1/documents").file(file))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", "/api/v1/documents/" + documentId))
                .andExpect(jsonPath("$.ingestionJobId").doesNotExist());
    }

    @SuppressWarnings("unchecked")
    private void executeIdempotentAction() throws Exception {
        org.mockito.BDDMockito.given(idempotencyService.execute(
                        any(), any(), any(), any(), any()))
                .willAnswer(invocation -> ((java.util.concurrent.Callable<DocumentAcceptedResponse>) invocation.getArgument(4)).call());
    }
}
