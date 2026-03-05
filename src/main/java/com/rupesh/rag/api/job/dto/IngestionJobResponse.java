package com.rupesh.rag.api.job.dto;

import java.util.List;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class IngestionJobResponse {

    private UUID jobId;
    private UUID documentId;
    private UUID documentVersionId;
    private String status;
    private int attemptCount;
    private int progressPercent;
    private String failureReason;
    private String nextAttemptAt;
    private List<StageView> stages;

    @Getter
    @Builder
    public static class StageView {
        private String stage;
        private String status;
        private String message;
        private Long durationMs;
    }
}
