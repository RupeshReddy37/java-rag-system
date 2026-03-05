package com.rupesh.rag.api.document;

import com.rupesh.rag.api.document.dto.DocumentAcceptedResponse;
import com.rupesh.rag.ingestion.service.DocumentCommandService;
import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;

@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentCommandController {

    private final DocumentCommandService documentCommandService;
    private final SecurityIdentityResolver securityIdentityResolver;

    @PostMapping
    public ResponseEntity<DocumentAcceptedResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            @RequestParam(value = "sourceUri", required = false) String sourceUri,
            @RequestParam(value = "accessTags", required = false) String accessTags,
            @RequestParam(value = "metadataJson", required = false) String metadataJson,
            Principal principal) throws IOException {
        EnterprisePrincipalContext context = securityIdentityResolver.resolveForDocuments(principal, tenantId, parseAccessTags(accessTags));
        return ResponseEntity.accepted().body(documentCommandService.upload(file, context.tenantId(), sourceUri, String.join(",", context.accessTags()), metadataJson));
    }

    @PostMapping("/{documentId}/reindex")
    public ResponseEntity<DocumentAcceptedResponse> reindex(
            @PathVariable UUID documentId,
            @RequestParam(value = "tenantId", required = false) String tenantId,
            Principal principal) {
        EnterprisePrincipalContext context = securityIdentityResolver.resolveForDocuments(principal, tenantId, null);
        return ResponseEntity.accepted().body(documentCommandService.reindex(documentId, context.tenantId()));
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
