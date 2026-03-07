package com.rupesh.rag.security;

import java.util.List;

public record EnterprisePrincipalContext(
        String tenantId,
        List<String> accessTags,
        String principalName,
        boolean authenticated) {
}
