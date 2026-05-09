package com.rupesh.rag.ingestion.model;

public enum IngestionJobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    RETRYING
}
