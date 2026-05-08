package com.rupesh.rag.api.query;

import com.rupesh.rag.api.query.dto.QueryRequest;
import com.rupesh.rag.api.query.dto.QueryResponse;
import com.rupesh.rag.platform.service.TenantRateLimitService;
import com.rupesh.rag.retrieval.model.SourceCitation;
import com.rupesh.rag.retrieval.service.EnterpriseQueryService;
import com.rupesh.rag.retrieval.service.QueryStreamListener;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.validation.Valid;
import java.io.IOException;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class StreamingQueryController {

    private static final long STREAM_TIMEOUT_MS = 180_000L;
    private final EnterpriseQueryService queryService;
    private final SecurityIdentityResolver identityResolver;
    private final TenantRateLimitService rateLimitService;
    private final Executor streamExecutor;
    private final Tracer tracer;

    public StreamingQueryController(
            EnterpriseQueryService queryService,
            SecurityIdentityResolver identityResolver,
            TenantRateLimitService rateLimitService,
            @Qualifier("queryStreamExecutor") Executor streamExecutor,
            Tracer tracer) {
        this.queryService = queryService;
        this.identityResolver = identityResolver;
        this.rateLimitService = rateLimitService;
        this.streamExecutor = streamExecutor;
        this.tracer = tracer;
    }

    @PostMapping(path = "/api/v1/queries:stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody QueryRequest request, Principal principal) {
        EnterprisePrincipalContext context = identityResolver.resolveForQuery(
                principal, request.getTenantId(), request.getAccessTags());
        rateLimitService.acquire(context.tenantId(), TenantRateLimitService.Operation.QUERY);
        request.setTenantId(context.tenantId());
        request.setAccessTags(context.accessTags());
        String traceId = currentTraceId();
        boolean includeDiagnostics = QueryResponseAccessControl.hasAdminScope(principal);
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MS);
        try {
            streamExecutor.execute(() -> {
                try {
                    QueryResponse response = queryService.queryStreaming(request, streamListener(emitter));
                    emitSummary(emitter, response, traceId, includeDiagnostics);
                } catch (RuntimeException ex) {
                    sendStableError(emitter);
                }
            });
        } catch (RuntimeException ex) {
            sendStableError(emitter);
        }
        return emitter;
    }

    private QueryStreamListener streamListener(SseEmitter emitter) {
        AtomicInteger sourceSequence = new AtomicInteger();
        AtomicInteger answerSequence = new AtomicInteger();
        return new QueryStreamListener() {
            @Override
            public void onSources(java.util.List<SourceCitation> citations) {
                for (SourceCitation citation : citations) {
                    send(emitter, SseEmitter.event()
                            .name("source")
                            .id("source-" + sourceSequence.incrementAndGet())
                            .data(citation));
                }
            }

            @Override
            public void onAnswerDelta(String delta) {
                if (delta == null || delta.isEmpty()) {
                    return;
                }
                int sequence = answerSequence.incrementAndGet();
                send(emitter, SseEmitter.event()
                        .name("answer")
                        .id("answer-" + sequence)
                        .data(Map.of("sequence", sequence, "content", delta)));
            }
        };
    }

    private void emitSummary(
            SseEmitter emitter,
            QueryResponse response,
            String traceId,
            boolean includeDiagnostics) {
        try {
            emitter.send(SseEmitter.event().name("summary").data(summary(response, traceId, includeDiagnostics)));
            emitter.complete();
        } catch (IOException ex) {
            emitter.completeWithError(ex);
        } catch (RuntimeException ex) {
            sendStableError(emitter);
        }
    }

    private void send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException ex) {
            throw new QueryStreamWriteException(ex);
        }
    }

    private Map<String, Object> summary(QueryResponse response, String traceId, boolean includeDiagnostics) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("conversationId", response.getConversationId());
        summary.put("activeVersionId", response.getActiveVersionId());
        summary.put("activeIndexVersion", response.getActiveIndexVersion());
        summary.put("traceId", traceId);
        Map<String, Object> diagnostics = response.getDiagnostics();
        Object contextTokens = diagnostics == null ? null : diagnostics.get("contextTokenCount");
        summary.put("usage", Map.of(
                "contextTokens", contextTokens == null ? 0 : contextTokens,
                "providerReported", false));
        if (includeDiagnostics) {
            summary.put("diagnostics", diagnostics == null ? Map.of() : diagnostics);
        }
        return summary;
    }

    private void sendStableError(SseEmitter emitter) {
        try {
            emitter.send(SseEmitter.event()
                    .name("error")
                    .data(Map.of("code", "QUERY_STREAM_FAILED")));
            emitter.complete();
        } catch (IOException sendFailure) {
            emitter.completeWithError(sendFailure);
        }
    }

    private String currentTraceId() {
        Span span = tracer.currentSpan();
        return span == null ? "" : span.context().traceId();
    }

    private static final class QueryStreamWriteException extends RuntimeException {
        private QueryStreamWriteException(IOException cause) {
            super(cause);
        }
    }
}
