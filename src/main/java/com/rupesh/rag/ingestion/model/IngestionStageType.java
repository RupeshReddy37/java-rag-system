package com.rupesh.rag.ingestion.model;

public enum IngestionStageType {
    RECEIVED,
    PARSING,
    OCR,
    NORMALIZATION,
    CHUNKING,
    EMBEDDING,
    INDEXING,
    FINALIZATION
}
