package com.rupesh.rag.api.query;

import com.rupesh.rag.api.query.dto.QueryRequest;
import com.rupesh.rag.api.query.dto.QueryResponse;
import com.rupesh.rag.retrieval.service.EnterpriseQueryService;
import com.rupesh.rag.security.EnterprisePrincipalContext;
import com.rupesh.rag.security.SecurityIdentityResolver;
import com.rupesh.rag.platform.service.TenantRateLimitService;
import jakarta.validation.Valid;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/query", "/api/v1/queries"})
@RequiredArgsConstructor
public class EnterpriseQueryController {

    private final EnterpriseQueryService enterpriseQueryService;
    private final SecurityIdentityResolver securityIdentityResolver;
    private final TenantRateLimitService tenantRateLimitService;

    @PostMapping
    public ResponseEntity<QueryResponse> query(@Valid @RequestBody QueryRequest request, Principal principal) {
        EnterprisePrincipalContext context = securityIdentityResolver.resolveForQuery(principal, request.getTenantId(), request.getAccessTags());
        tenantRateLimitService.acquire(context.tenantId(), TenantRateLimitService.Operation.QUERY);
        request.setTenantId(context.tenantId());
        request.setAccessTags(context.accessTags());
        return ResponseEntity.ok(QueryResponseAccessControl.filter(enterpriseQueryService.query(request), principal));
    }
}
