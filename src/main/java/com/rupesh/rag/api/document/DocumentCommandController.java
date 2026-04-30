package com.rupesh.rag.api.document;

import com.rupesh.rag.api.document.dto.DocumentAcceptedResponse;
import com.rupesh.rag.ingestion.service.DocumentCommandService;
import com.rupesh.rag.ingestion.service.DocumentDeletionService;
import com.rupesh.rag.common.util.HashUtil;
import com.rupesh.rag.platform.service.IdempotencyService;
import com.rupesh.rag.platform.service.TenantRateLimitService;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping({"/api/documents", "/api/v1/documents"})
@RequiredArgsConstructor
public class DocumentCommandController {

    private final DocumentCommandService documentCommandService;
    private final SecurityIdentityResolver securityIdentityResolver;
    private final IdempotencyService idempotencyService;
    private final DocumentDeletionService documentDeletionService;
    private final TenantRateLimitService tenantRateLimitService;

    @PostMapping
    public ResponseEntity<DocumentAcceptedResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "sourceUri", required = false) String sourceUri,
            @RequestParam(value = "accessTags", required = false) String accessTags,
            @RequestParam(value = "metadataJson", required = false) String metadataJson,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Principal principal) throws IOException {
        EnterprisePrincipalContext context = securityIdentityResolver.resolveForDocuments(principal, tenantId, parseAccessTags(accessTags));
        tenantRateLimitService.acquire(context.tenantId(), TenantRateLimitService.Operation.WRITE);
        String effectiveAccessTags = String.join(",", context.accessTags());
        DocumentAcceptedResponse response;
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            response = documentCommandService.upload(
                    file, context.tenantId(), sourceUri, effectiveAccessTags, metadataJson);
        } else {
            String requestHash = HashUtil.generateSha256(
                    HashUtil.generateSha256(file) + "|" + sourceUri + "|" + effectiveAccessTags + "|" + metadataJson);
            response = idempotencyService.execute(
                    context.tenantId(),
                    "DOCUMENT_UPLOAD",
                    idempotencyKey,
                    requestHash,
                    () -> documentCommandService.upload(
                            file, context.tenantId(), sourceUri, effectiveAccessTags, metadataJson));
        }
        return accepted(response);
    }

    @PostMapping("/{documentId}/reindex")
    public ResponseEntity<DocumentAcceptedResponse> reindex(
            @PathVariable UUID documentId,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Principal principal) throws IOException {
        EnterprisePrincipalContext context = securityIdentityResolver.resolveForDocuments(principal, tenantId, null);
        tenantRateLimitService.acquire(context.tenantId(), TenantRateLimitService.Operation.WRITE);
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return accepted(documentCommandService.reindex(documentId, context.tenantId()));
        }
        String requestHash = HashUtil.generateSha256(documentId + "|" + context.tenantId());
        return accepted(idempotencyService.execute(
                context.tenantId(),
                "DOCUMENT_REINDEX",
                idempotencyKey,
                requestHash,
                () -> documentCommandService.reindex(documentId, context.tenantId())));
    }

    @DeleteMapping("/{documentId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID documentId,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            Principal principal) {
        EnterprisePrincipalContext context = securityIdentityResolver.resolveForDocuments(principal, tenantId, null);
        tenantRateLimitService.acquire(context.tenantId(), TenantRateLimitService.Operation.WRITE);
        documentDeletionService.requestDeletion(documentId, context.tenantId());
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/documents/" + documentId))
                .build();
    }

    private ResponseEntity<DocumentAcceptedResponse> accepted(DocumentAcceptedResponse response) {
        URI location = response.getIngestionJobId() == null
                ? URI.create("/api/v1/documents/" + response.getDocumentId())
                : URI.create("/api/v1/ingestion-jobs/" + response.getIngestionJobId());
        return ResponseEntity.accepted().location(location).body(response);
    }

    private java.util.List<String> parseAccessTags(String accessTags) {
        if (accessTags == null || accessTags.isBlank()) {
            return java.util.List.of();
        }
        return java.util.Arrays.stream(accessTags.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }
}
