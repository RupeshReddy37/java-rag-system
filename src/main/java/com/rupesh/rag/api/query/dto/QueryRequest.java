package com.rupesh.rag.api.query.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class QueryRequest {

    @NotBlank
    private String query;

    private UUID documentId;

    private UUID documentVersionId;

    private UUID conversationId;

    private String tenantId;

    private Integer topK;

    private List<String> accessTags;

    private Integer lexicalTopK;
}
