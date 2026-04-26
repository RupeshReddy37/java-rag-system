package com.rupesh.rag.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rupesh.rag.api.document.DocumentCommandController;
import com.rupesh.rag.api.document.dto.DocumentAcceptedResponse;
import com.rupesh.rag.ingestion.service.DocumentCommandService;
import com.rupesh.rag.ingestion.service.DocumentDeletionService;
import com.rupesh.rag.platform.service.IdempotencyService;
import com.rupesh.rag.platform.service.TenantRateLimitService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
        controllers = DocumentCommandController.class,
        properties = {
            "enterprise.rag.security.enabled=true",
            "enterprise.rag.security.issuer-uri=https://issuer.example.com",
            "enterprise.rag.security.audience=rag-api"
        })
@Import(SecurityConfiguration.class)
@EnableConfigurationProperties(com.rupesh.rag.platform.config.EnterpriseRagProperties.class)
class SecurityConfigurationTest {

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

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void rejectsUnauthenticatedUpload() throws Exception {
        mockMvc.perform(multipart("/api/v1/documents").file(file()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTokenWithoutIngestionScope() throws Exception {
        mockMvc.perform(multipart("/api/v1/documents")
                        .file(file())
                        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_rag.read"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void permitsTokenWithIngestionScope() throws Exception {
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForDocuments(any(), eq(null), eq(List.of())))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "subject", true));
        org.mockito.BDDMockito.given(documentCommandService.upload(any(), eq("tenant-a"), eq(null), eq("tenant-a"), eq(null)))
                .willReturn(DocumentAcceptedResponse.builder()
                        .documentId(documentId)
                        .versionId(versionId)
                        .ingestionJobId(jobId)
                        .status("QUEUED")
                        .build());

        mockMvc.perform(multipart("/api/v1/documents")
                        .file(file())
                        .with(jwt()
                                .jwt(builder -> builder.claim("tenant_id", "tenant-a"))
                                .authorities(new SimpleGrantedAuthority("SCOPE_rag.ingest"))))
                .andExpect(status().isAccepted());
    }

    @Test
    void deletionRequiresDedicatedDeleteScope() throws Exception {
        UUID documentId = UUID.randomUUID();
        mockMvc.perform(delete("/api/v1/documents/{documentId}", documentId)
                        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_rag.ingest"))))
                .andExpect(status().isForbidden());

        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForDocuments(any(), eq(null), eq(null)))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "subject", true));
        mockMvc.perform(delete("/api/v1/documents/{documentId}", documentId)
                        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_rag.delete"))))
                .andExpect(status().isAccepted());
    }

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "design.txt", "text/plain", "design".getBytes());
    }
}
