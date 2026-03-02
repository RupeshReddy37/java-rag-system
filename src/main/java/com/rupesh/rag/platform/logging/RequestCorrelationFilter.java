package com.rupesh.rag.platform.logging;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

public class RequestCorrelationFilter extends OncePerRequestFilter {

    static final String REQUEST_ID_KEY = "requestId";
    static final String HTTP_METHOD_KEY = "httpMethod";
    static final String REQUEST_PATH_KEY = "requestPath";
    static final String TENANT_ID_KEY = "tenantId";
    static final String PRINCIPAL_KEY = "principal";

    private final EnterpriseRagProperties properties;

    public RequestCorrelationFilter(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String requestIdHeader = properties.getObservability().getLogging().getRequestIdHeader();
        String tenantHeader = properties.getObservability().getLogging().getTenantHeader();
        String requestId = firstNonBlank(request.getHeader(requestIdHeader), UUID.randomUUID().toString());
        String tenantId = firstNonBlank(request.getHeader(tenantHeader), "unknown");
        Principal principal = request.getUserPrincipal();
        String principalName = principal == null ? "anonymous" : principal.getName();

        MDC.put(REQUEST_ID_KEY, requestId);
        MDC.put(HTTP_METHOD_KEY, request.getMethod());
        MDC.put(REQUEST_PATH_KEY, request.getRequestURI());
        MDC.put(TENANT_ID_KEY, tenantId);
        MDC.put(PRINCIPAL_KEY, principalName);
        response.setHeader(requestIdHeader, requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(REQUEST_ID_KEY);
            MDC.remove(HTTP_METHOD_KEY);
            MDC.remove(REQUEST_PATH_KEY);
            MDC.remove(TENANT_ID_KEY);
            MDC.remove(PRINCIPAL_KEY);
        }
    }

    private String firstNonBlank(String preferred, String fallback) {
        if (preferred == null || preferred.isBlank()) {
            return fallback;
        }
        return preferred.trim();
    }
}
