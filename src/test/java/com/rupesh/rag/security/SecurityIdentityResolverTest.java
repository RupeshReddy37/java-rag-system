package com.rupesh.rag.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

class SecurityIdentityResolverTest {

    private final EnterpriseRagProperties properties = new EnterpriseRagProperties();
    private final SecurityIdentityResolver resolver = new SecurityIdentityResolver(properties);

    @Test
    void resolvesTenantAndNarrowsAccessTagsFromJwt() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("tenant_id", "tenant-a")
                .claim("access_tags", List.of("tenant-a", "finance", "legal"))
                .subject("alice")
                .build();
        Authentication authentication = authenticated(jwt);

        EnterprisePrincipalContext context = resolver.resolveForQuery(
                authentication,
                "tenant-a",
                List.of("finance", "unknown"));

        assertThat(context.tenantId()).isEqualTo("tenant-a");
        assertThat(context.accessTags()).containsExactly("finance");
        assertThat(context.authenticated()).isTrue();
    }

    @Test
    void rejectsTenantMismatchAgainstAuthenticatedIdentity() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("tenant_id", "tenant-a")
                .subject("alice")
                .build();
        Authentication authentication = authenticated(jwt);

        assertThatThrownBy(() -> resolver.resolveForDocuments(authentication, "tenant-b", List.of("tenant-b")))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("tenant");
    }

    @Test
    void rejectsMissingAuthenticationWhenSecurityEnabled() {
        assertThatThrownBy(() -> resolver.resolveForDocuments(null, null, null))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }

    @Test
    void rejectsAuthenticatedTokenWithoutConfiguredTenantClaim() {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("tenant", "legacy-tenant")
                .subject("alice")
                .build();

        assertThatThrownBy(() -> resolver.resolveForDocuments(authenticated(jwt), null, null))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("tenant_id");
    }

    @Test
    void developmentModeFallsBackToDefaultTenantWithoutAuthentication() {
        properties.getSecurity().setEnabled(false);
        EnterprisePrincipalContext context = resolver.resolveForDocuments(null, null, null);

        assertThat(context.tenantId()).isEqualTo("default-tenant");
        assertThat(context.accessTags()).containsExactly("default-tenant");
        assertThat(context.authenticated()).isFalse();
    }

    private Authentication authenticated(Jwt jwt) {
        Authentication authentication = mock(Authentication.class);
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authentication.getPrincipal()).thenReturn(jwt);
        when(authentication.getName()).thenReturn(jwt.getSubject());
        return authentication;
    }
}
