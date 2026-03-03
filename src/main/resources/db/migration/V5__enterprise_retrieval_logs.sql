CREATE TABLE IF NOT EXISTS retrieval_logs (
    id UUID PRIMARY KEY,
    tenant_id VARCHAR(128) NOT NULL,
    document_id UUID NOT NULL REFERENCES documents (id),
    document_version_id UUID NOT NULL REFERENCES document_versions (id),
    conversation_id UUID,
    raw_query TEXT NOT NULL,
    rewritten_query TEXT,
    normalized_query TEXT,
    expanded_query TEXT,
    dense_candidate_count INTEGER NOT NULL,
    lexical_candidate_count INTEGER NOT NULL,
    final_chunk_count INTEGER NOT NULL,
    top_k INTEGER NOT NULL,
    embed_ms BIGINT,
    dense_search_ms BIGINT,
    lexical_search_ms BIGINT,
    rerank_ms BIGINT,
    generate_ms BIGINT,
    total_ms BIGINT,
    reranker_provider VARCHAR(128),
    index_alias VARCHAR(128),
    access_tags_json JSONB,
    applied_filters_json JSONB,
    diagnostics_json JSONB,
    citations_json JSONB,
    created_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_retrieval_logs_document_version_created_at
    ON retrieval_logs (document_version_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_retrieval_logs_tenant_created_at
    ON retrieval_logs (tenant_id, created_at DESC);
