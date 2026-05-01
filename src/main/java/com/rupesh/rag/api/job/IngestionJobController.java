package com.rupesh.rag.api.job;

import com.rupesh.rag.api.job.dto.IngestionJobResponse;
import com.rupesh.rag.ingestion.service.IngestionJobQueryService;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import java.security.Principal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/ingestion-jobs", "/api/v1/ingestion-jobs"})
@RequiredArgsConstructor
public class IngestionJobController {

    private final IngestionJobQueryService ingestionJobQueryService;
    private final SecurityIdentityResolver securityIdentityResolver;

    @GetMapping("/{jobId}")
    public ResponseEntity<IngestionJobResponse> getJob(@PathVariable UUID jobId, Principal principal) {
        EnterprisePrincipalContext context = securityIdentityResolver.resolveForQuery(principal, null, null);
        return ResponseEntity.ok(ingestionJobQueryService.get(jobId, context.tenantId()));
    }
}
