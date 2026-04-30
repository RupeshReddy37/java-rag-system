package com.rupesh.rag.api.document.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@JsonDeserialize(builder = DocumentAcceptedResponse.DocumentAcceptedResponseBuilder.class)
public class DocumentAcceptedResponse {

    private UUID documentId;
    private UUID versionId;
    private UUID ingestionJobId;
    private String status;

    @JsonPOJOBuilder(withPrefix = "")
    public static class DocumentAcceptedResponseBuilder {
    }
}
