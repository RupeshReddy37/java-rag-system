package com.rupesh.rag.api.query;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.api.query.dto.QueryResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;

class QueryResponseAccessControlTest {

    @Test
    void removesDiagnosticsForNormalReaders() {
        QueryResponse response = response();
        TestingAuthenticationToken reader = new TestingAuthenticationToken(
                "reader", "credentials", "SCOPE_rag.read");

        assertThat(QueryResponseAccessControl.filter(response, reader).getDiagnostics()).isNull();
    }

    @Test
    void preservesDiagnosticsOnlyForAdministrators() {
        QueryResponse response = response();
        TestingAuthenticationToken administrator = new TestingAuthenticationToken(
                "administrator", "credentials", "SCOPE_rag.read", "SCOPE_rag.admin");

        assertThat(QueryResponseAccessControl.filter(response, administrator).getDiagnostics())
                .containsEntry("rewrittenQuery", "confidential rewrite");
    }

    private QueryResponse response() {
        return QueryResponse.builder()
                .answer("Grounded answer [S1]")
                .diagnostics(Map.of("rewrittenQuery", "confidential rewrite"))
                .build();
    }
}
