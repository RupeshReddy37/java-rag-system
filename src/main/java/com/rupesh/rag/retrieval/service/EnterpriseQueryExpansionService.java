package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class EnterpriseQueryExpansionService {

    private final EnterpriseRagProperties properties;

    public EnterpriseQueryExpansionService(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    public String expand(String normalizedQuery) {
        if (!properties.getRetrieval().isEnableQueryExpansion()
                || normalizedQuery == null
                || normalizedQuery.isBlank()) {
            return normalizedQuery;
        }

        String expanded = normalizedQuery;
        for (Map.Entry<String, String> entry : properties.getRetrieval().getQueryExpansionSynonyms().entrySet()) {
            String token = entry.getKey();
            if (expanded.matches(".*\\b" + Pattern.quote(token) + "\\b.*")) {
                expanded = expanded + " " + entry.getValue();
            }
        }
        return expanded.trim();
    }
}
