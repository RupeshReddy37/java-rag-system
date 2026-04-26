package com.rupesh.rag.security;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

@Service
public class SecurityIdentityResolver {

    private final EnterpriseRagProperties properties;

    public SecurityIdentityResolver(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    public EnterprisePrincipalContext resolveForDocuments(Principal principal, String requestedTenantId, List<String> requestedAccessTags) {
        Authentication authentication = authentication(principal);
        String tenantId = resolveTenantId(authentication, requestedTenantId);
        List<String> allowedAccessTags = resolveAllowedAccessTags(authentication, tenantId);
        List<String> effectiveAccessTags = narrowAccessTags(allowedAccessTags, requestedAccessTags, tenantId);
        return new EnterprisePrincipalContext(tenantId, effectiveAccessTags, principalName(authentication), isAuthenticated(authentication));
    }

    public EnterprisePrincipalContext resolveForQuery(Principal principal, String requestedTenantId, List<String> requestedAccessTags) {
        return resolveForDocuments(principal, requestedTenantId, requestedAccessTags);
    }

    private String resolveTenantId(Authentication authentication, String requestedTenantId) {
        String authenticatedTenantId = tenantFromAuthentication(authentication);
        if (authenticatedTenantId != null && !authenticatedTenantId.isBlank()) {
            if (requestedTenantId != null && !requestedTenantId.isBlank() && !authenticatedTenantId.equals(requestedTenantId.trim())) {
                throw new AccessDeniedException("Requested tenant does not match authenticated tenant");
            }
            return authenticatedTenantId;
        }
        if (properties.getSecurity().isEnabled()) {
            if (!isAuthenticated(authentication)) {
                throw new AuthenticationCredentialsNotFoundException("Authentication is required");
            }
            throw new AccessDeniedException(
                    "Authenticated token is missing required tenant claim " + properties.getSecurity().getTenantClaim());
        }
        if (requestedTenantId != null && !requestedTenantId.isBlank()) {
            return requestedTenantId.trim();
        }
        return properties.getSecurity().getDefaultTenantId();
    }

    private List<String> resolveAllowedAccessTags(Authentication authentication, String tenantId) {
        List<String> fromAuthentication = accessTagsFromAuthentication(authentication);
        if (!fromAuthentication.isEmpty()) {
            return fromAuthentication;
        }
        return List.of(tenantId);
    }

    private List<String> narrowAccessTags(List<String> allowedAccessTags, List<String> requestedAccessTags, String tenantId) {
        if (requestedAccessTags == null || requestedAccessTags.isEmpty()) {
            return allowedAccessTags;
        }
        Set<String> allowed = new LinkedHashSet<>(allowedAccessTags);
        List<String> narrowed = requestedAccessTags.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .filter(allowed::contains)
                .distinct()
                .toList();
        return narrowed.isEmpty() ? List.of(tenantId) : narrowed;
    }

    private String tenantFromAuthentication(Authentication authentication) {
        if (!isAuthenticated(authentication)) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof Jwt jwt) {
            Object claimValue = jwt.getClaims().get(properties.getSecurity().getTenantClaim());
            if (claimValue != null) {
                return claimValue.toString();
            }
            if (properties.getSecurity().isEnabled()) {
                return null;
            }
            for (String fallback : List.of("tenantId", "tenant", "org")) {
                Object fallbackValue = jwt.getClaims().get(fallback);
                if (fallbackValue != null) {
                    return fallbackValue.toString();
                }
            }
        }
        return null;
    }

    private List<String> accessTagsFromAuthentication(Authentication authentication) {
        if (!isAuthenticated(authentication)) {
            return List.of();
        }
        Object principal = authentication.getPrincipal();
        if (!(principal instanceof Jwt jwt)) {
            return List.of();
        }
        Set<String> tags = new LinkedHashSet<>();
        for (String claimName : properties.getSecurity().getAccessTagClaims()) {
            Object claimValue = jwt.getClaims().get(claimName);
            tags.addAll(asStrings(claimValue));
        }
        return tags.stream().filter(value -> !value.isBlank()).toList();
    }

    private List<String> asStrings(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof String stringValue) {
            return List.of(stringValue.split(",")).stream().map(String::trim).filter(item -> !item.isBlank()).toList();
        }
        if (value instanceof Collection<?> collection) {
            List<String> values = new ArrayList<>();
            for (Object entry : collection) {
                if (entry != null) {
                    values.add(entry.toString().trim());
                }
            }
            return values;
        }
        if (value instanceof Map<?, ?> mapValue) {
            return mapValue.values().stream().filter(Objects::nonNull).map(Object::toString).map(String::trim).toList();
        }
        return List.of(value.toString().trim());
    }

    private Authentication authentication(Principal principal) {
        if (principal instanceof Authentication authentication) {
            return authentication;
        }
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (current != null) {
            return current;
        }
        return null;
    }

    private boolean isAuthenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated();
    }

    private String principalName(Authentication authentication) {
        return authentication == null ? "anonymous" : authentication.getName();
    }
}
