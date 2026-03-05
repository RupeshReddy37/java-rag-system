package com.rupesh.rag.api.document.dto;

import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class DocumentAcceptedResponse {

    private UUID documentId;
    private UUID versionId;
    private UUID ingestionJobId;
    private String status;
}
