package com.rupesh.rag.api.query;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rupesh.rag.api.query.dto.QueryRequest;
import com.rupesh.rag.api.query.dto.QueryResponse;
import com.rupesh.rag.platform.service.TenantRateLimitService;
import com.rupesh.rag.retrieval.model.SourceCitation;
import com.rupesh.rag.retrieval.service.EnterpriseQueryService;
import com.rupesh.rag.retrieval.service.QueryStreamListener;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import io.micrometer.tracing.Tracer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(StreamingQueryController.class)
@AutoConfigureMockMvc(addFilters = false)
class StreamingQueryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EnterpriseQueryService queryService;

    @MockitoBean
    private SecurityIdentityResolver identityResolver;

    @MockitoBean
    private TenantRateLimitService rateLimitService;

    @MockitoBean(name = "queryStreamExecutor")
    private Executor streamExecutor;

    @MockitoBean
    private Tracer tracer;

    @BeforeEach
    void runStreamingTaskInTestThread() {
        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(streamExecutor).execute(any(Runnable.class));
    }

    @Test
    void emitsSourcesAnswerChunksAndTerminalSummaryWithoutReaderDiagnostics() throws Exception {
        UUID conversationId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID chunkId = UUID.randomUUID();
        org.mockito.BDDMockito.given(identityResolver.resolveForQuery(any(), eq(null), eq(null)))
                .willReturn(new EnterprisePrincipalContext("tenant-a", List.of("tenant-a"), "reader", true));
        QueryResponse response = QueryResponse.builder()
                        .conversationId(conversationId)
                        .answer("Grounded answer [S1]")
                        .citations(List.of(SourceCitation.builder()
                                .citationId("S1")
                                .documentId(documentId)
                                .chunkId(chunkId)
                                .contentPreview("Evidence")
                                .build()))
                        .diagnostics(Map.of("contextTokenCount", 42, "rewrittenQuery", "secret"))
                        .build();
        org.mockito.Mockito.when(queryService.queryStreaming(any(QueryRequest.class), any(QueryStreamListener.class)))
                .thenAnswer(invocation -> {
                    QueryStreamListener listener = invocation.getArgument(1);
                    listener.onSources(response.getCitations());
                    listener.onAnswerDelta("Grounded ");
                    listener.onAnswerDelta("answer [S1]");
                    return response;
                });

        MvcResult started = mockMvc.perform(post("/api/v1/queries:stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .content("{\"query\":\"What is RAG?\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(started))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andExpect(content().string(containsString("event:source")))
                .andExpect(content().string(containsString("event:answer")))
                .andExpect(content().string(containsString("event:summary")))
                .andExpect(content().string(containsString("contextTokens")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("rewrittenQuery"))));
    }
}
