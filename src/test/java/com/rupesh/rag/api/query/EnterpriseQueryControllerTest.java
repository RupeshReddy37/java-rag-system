package com.rupesh.rag.api.query;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rupesh.rag.api.query.dto.QueryRequest;
import com.rupesh.rag.api.query.dto.QueryResponse;
import com.rupesh.rag.retrieval.service.EnterpriseQueryService;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import com.rupesh.rag.platform.service.TenantRateLimitService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(EnterpriseQueryController.class)
@AutoConfigureMockMvc(addFilters = false)
class EnterpriseQueryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EnterpriseQueryService enterpriseQueryService;

    @MockitoBean
    private SecurityIdentityResolver securityIdentityResolver;

    @MockitoBean
    private TenantRateLimitService tenantRateLimitService;

    @ParameterizedTest
    @ValueSource(strings = {"/api/query", "/api/v1/queries"})
    void acceptsBoundedQueryFromLegacyAndV1Routes(String route) throws Exception {
        UUID conversationId = UUID.randomUUID();
        org.mockito.BDDMockito.given(securityIdentityResolver.resolveForQuery(any(), eq(null), eq(null)))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "tester", true));
        org.mockito.BDDMockito.given(enterpriseQueryService.query(any(QueryRequest.class)))
                .willReturn(QueryResponse.builder()
                        .conversationId(conversationId)
                        .answer("Grounded answer")
                        .citations(List.of())
                        .build());

        mockMvc.perform(post(route)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"What is RAG?\",\"topK\":50,\"lexicalTopK\":100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value(conversationId.toString()))
                .andExpect(jsonPath("$.answer").value("Grounded answer"));
    }

    @Test
    void rejectsQueryLongerThanFourThousandCharacters() throws Exception {
        String body = "{\"query\":\"" + "a".repeat(4001) + "\"}";

        mockMvc.perform(post("/api/v1/queries")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.query").exists());

        verifyNoInteractions(enterpriseQueryService);
    }

    @Test
    void rejectsOutOfRangeRetrievalLimits() throws Exception {
        mockMvc.perform(post("/api/v1/queries")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"What is RAG?\",\"topK\":0,\"lexicalTopK\":101}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.topK").exists())
                .andExpect(jsonPath("$.errors.lexicalTopK").exists());

        verifyNoInteractions(enterpriseQueryService);
    }

    @Test
    void rejectsMalformedJsonAsProblemDetail() throws Exception {
        mockMvc.perform(post("/api/v1/queries")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }
}
