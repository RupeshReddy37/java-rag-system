package com.rupesh.rag.api.query.dto;

import com.rupesh.rag.retrieval.model.SourceCitation;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class QueryResponse {

    private UUID conversationId;
    private String answer;
    private List<SourceCitation> citations;
    private Map<String, Object> diagnostics;
    private UUID activeVersionId;
    private String activeIndexVersion;
}
