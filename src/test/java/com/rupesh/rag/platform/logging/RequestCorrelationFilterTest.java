package com.rupesh.rag.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.ServletException;
import java.io.IOException;
import java.security.Principal;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestCorrelationFilterTest {

    @Test
    void populatesMdcAndEchoesRequestIdHeader() throws ServletException, IOException {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        RequestCorrelationFilter filter = new RequestCorrelationFilter(properties);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/query");
        request.addHeader("X-Request-Id", "req-123");
        request.addHeader("X-Tenant-Id", "tenant-a");
        request.setUserPrincipal((Principal) () -> "alice");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> requestId = new AtomicReference<>();
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> tenant = new AtomicReference<>();
        AtomicReference<String> principal = new AtomicReference<>();

        FilterChain chain = new FilterChain() {
            @Override
            public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse) {
            requestId.set(MDC.get("requestId"));
            method.set(MDC.get("httpMethod"));
            path.set(MDC.get("requestPath"));
            tenant.set(MDC.get("tenantId"));
            principal.set(MDC.get("principal"));
            }
        };

        filter.doFilter(request, response, chain);

        assertThat(requestId.get()).isEqualTo("req-123");
        assertThat(method.get()).isEqualTo("POST");
        assertThat(path.get()).isEqualTo("/api/query");
        assertThat(tenant.get()).isEqualTo("tenant-a");
        assertThat(principal.get()).isEqualTo("alice");
        assertThat(response.getHeader("X-Request-Id")).isEqualTo("req-123");
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }
}
