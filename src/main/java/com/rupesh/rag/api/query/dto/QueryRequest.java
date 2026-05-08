package com.rupesh.rag.api.query.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class QueryRequest {

    @NotBlank
    @Size(max = 4000)
    private String query;

    private UUID documentId;

    @Size(max = 100)
    private List<UUID> documentIds;

    private UUID documentVersionId;

    private UUID conversationId;

    private String tenantId;

    @Min(1)
    @Max(50)
    private Integer topK;

    private List<String> accessTags;

    @Min(1)
    @Max(100)
    private Integer lexicalTopK;
}
