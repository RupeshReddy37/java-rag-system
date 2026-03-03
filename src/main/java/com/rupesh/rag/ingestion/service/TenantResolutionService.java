package com.rupesh.rag.ingestion.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import org.springframework.stereotype.Service;

@Service
public class TenantResolutionService {

    private final EnterpriseRagProperties properties;

    public TenantResolutionService(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    public String resolve(String requestedTenantId) {
        if (requestedTenantId == null || requestedTenantId.isBlank()) {
            return properties.getSecurity().getDefaultTenantId();
        }
        return requestedTenantId.trim();
    }
}
