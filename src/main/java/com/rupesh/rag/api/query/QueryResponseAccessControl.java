package com.rupesh.rag.api.query;

import com.rupesh.rag.api.query.dto.QueryResponse;
import java.security.Principal;
import org.springframework.security.core.Authentication;

final class QueryResponseAccessControl {

    private QueryResponseAccessControl() {
    }

    static QueryResponse filter(QueryResponse response, Principal principal) {
        if (hasAdminScope(principal)) {
            return response;
        }
        return QueryResponse.builder()
                .conversationId(response.getConversationId())
                .answer(response.getAnswer())
                .citations(response.getCitations())
                .activeVersionId(response.getActiveVersionId())
                .activeIndexVersion(response.getActiveIndexVersion())
                .build();
    }

    static boolean hasAdminScope(Principal principal) {
        return principal instanceof Authentication authentication
                && authentication.getAuthorities().stream()
                        .anyMatch(authority -> authority.getAuthority().equals("SCOPE_rag.admin"));
    }
}
