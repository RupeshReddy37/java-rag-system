package com.rupesh.rag.api.job;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rupesh.rag.api.job.dto.IngestionJobResponse;
import com.rupesh.rag.ingestion.service.IngestionJobQueryService;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(IngestionJobController.class)
@AutoConfigureMockMvc(addFilters = false)
class IngestionJobControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private IngestionJobQueryService ingestionJobQueryService;

    @MockBean
    private SecurityIdentityResolver securityIdentityResolver;

    @Test
    void returnsTenantScopedJobView() throws Exception {
        UUID jobId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForQuery(any(), eq(null), eq(null)))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "tester", true));
        org.mockito.BDDMockito.given(ingestionJobQueryService.get(jobId, "tenant-a"))
                .willReturn(IngestionJobResponse.builder()
                        .jobId(jobId)
                        .documentId(documentId)
                        .documentVersionId(versionId)
                        .status("COMPLETED")
                        .attemptCount(1)
                        .progressPercent(100)
                        .stages(List.of(IngestionJobResponse.StageView.builder()
                                .stage("INDEXING")
                                .status("COMPLETED")
                                .message("stored")
                                .durationMs(22L)
                                .build()))
                        .build());

        mockMvc.perform(get("/api/ingestion-jobs/{jobId}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value(jobId.toString()))
                .andExpect(jsonPath("$.documentId").value(documentId.toString()))
                .andExpect(jsonPath("$.documentVersionId").value(versionId.toString()))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.progressPercent").value(100))
                .andExpect(jsonPath("$.stages[0].stage").value("INDEXING"));
    }
}
