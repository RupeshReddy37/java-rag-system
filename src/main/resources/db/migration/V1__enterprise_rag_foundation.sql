CREATE TABLE IF NOT EXISTS documents (
    id UUID PRIMARY KEY,
    tenant_id VARCHAR(128) DEFAULT 'default-tenant',
    file_name VARCHAR(1024) NOT NULL,
    sha256_hash VARCHAR(128) NOT NULL UNIQUE,
    storage_path VARCHAR(2048) NOT NULL,
    file_size BIGINT NOT NULL,
    mime_type VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL,
    active_version INTEGER DEFAULT 0,
    active_version_id UUID,
    uploaded_at TIMESTAMPTZ,
    processed_at TIMESTAMPTZ,
    access_tags_json JSONB,
    source_metadata_json JSONB
);

CREATE TABLE IF NOT EXISTS document_versions (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents (id),
    version_number INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    parser_version VARCHAR(128) NOT NULL,
    embedding_model VARCHAR(128) NOT NULL,
    index_alias VARCHAR(128) NOT NULL,
    language_code VARCHAR(32),
    page_count INTEGER,
    total_chunks INTEGER,
    created_at TIMESTAMPTZ,
    activated_at TIMESTAMPTZ,
    metadata_json JSONB,
    CONSTRAINT uq_document_version UNIQUE (document_id, version_number)
);

CREATE TABLE IF NOT EXISTS ingestion_jobs (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents (id),
    document_version_id UUID NOT NULL REFERENCES document_versions (id),
    job_type VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    attempt_count INTEGER NOT NULL,
    progress_percent INTEGER NOT NULL,
    failure_reason TEXT,
    created_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS ingestion_stage_runs (
    id UUID PRIMARY KEY,
    ingestion_job_id UUID NOT NULL REFERENCES ingestion_jobs (id),
    stage VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    message TEXT,
    duration_ms BIGINT,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS extraction_artifacts (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents (id),
    document_version_id UUID NOT NULL REFERENCES document_versions (id),
    artifact_type VARCHAR(128) NOT NULL,
    artifact_path VARCHAR(2048) NOT NULL,
    metadata_json JSONB,
    created_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS chunks (
    chunk_id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents (id),
    document_version_id UUID,
    chunk_ordinal INTEGER,
    content TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS chunk_metadata (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents (id),
    document_version_id UUID NOT NULL REFERENCES document_versions (id),
    chunk_id UUID NOT NULL REFERENCES chunks (chunk_id),
    chunk_index INTEGER NOT NULL,
    page_number INTEGER,
    section_title TEXT,
    subsection_title TEXT,
    section_path TEXT,
    content_kind VARCHAR(64),
    token_count INTEGER NOT NULL,
    document_hash VARCHAR(128) NOT NULL,
    embedding_model VARCHAR(128) NOT NULL,
    index_alias VARCHAR(128) NOT NULL,
    metadata_json JSONB
);

CREATE TABLE IF NOT EXISTS legacy_documents (
    id UUID PRIMARY KEY,
    file_name VARCHAR(1024),
    sha256_hash VARCHAR(128) UNIQUE,
    storage_path VARCHAR(2048),
    file_size BIGINT,
    mime_type VARCHAR(255),
    status VARCHAR(32),
    uploaded_at TIMESTAMPTZ,
    processed_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS legacy_chunks (
    chunk_id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES legacy_documents (id),
    content TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS legacy_chunks_metadata (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES legacy_documents (id),
    chunk_id UUID NOT NULL REFERENCES legacy_chunks (chunk_id),
    chunk_index INTEGER,
    page_number INTEGER,
    section_title TEXT,
    subsection_title TEXT,
    chunk_text TEXT,
    token_count INTEGER,
    document_hash VARCHAR(128),
    qdrant_point_id VARCHAR(128)
);

CREATE TABLE IF NOT EXISTS legacy_document_metadata (
    document_id UUID PRIMARY KEY REFERENCES legacy_documents (id),
    file_name VARCHAR(1024),
    mime_type VARCHAR(255),
    page_count INTEGER,
    upload_date TIMESTAMPTZ,
    total_sections INTEGER,
    total_chunks INTEGER,
    avg_chunk_size DOUBLE PRECISION,
    max_chunk_size INTEGER,
    min_chunk_size INTEGER,
    processing_time_ms BIGINT,
    metrics JSONB
);

CREATE TABLE IF NOT EXISTS legacy_ingestion_logs (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES legacy_documents (id),
    stage VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    message TEXT,
    created_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS legacy_retrieval_logs (
    id UUID PRIMARY KEY,
    query TEXT,
    expanded_query TEXT,
    rewritten_query TEXT,
    intent VARCHAR(255),
    topic VARCHAR(255),
    candidate_count INTEGER,
    final_chunk_count INTEGER,
    top_k INTEGER,
    querry_ms BIGINT,
    embed_ms BIGINT,
    search_ms BIGINT,
    rerank_ms BIGINT,
    generate_ms BIGINT,
    total_ms BIGINT,
    document_ids TEXT,
    created_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS embeddings_manifest (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents (id),
    document_version_id UUID NOT NULL REFERENCES document_versions (id),
    embedding_provider VARCHAR(128) NOT NULL,
    embedding_model VARCHAR(128) NOT NULL,
    dimensions INTEGER NOT NULL,
    chunk_count INTEGER NOT NULL,
    index_alias VARCHAR(128) NOT NULL,
    metadata_json JSONB,
    created_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS conversations (
    id UUID PRIMARY KEY,
    tenant_id VARCHAR(128) NOT NULL,
    messages_json JSONB NOT NULL,
    updated_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS audit_events (
    id UUID PRIMARY KEY,
    event_type VARCHAR(128) NOT NULL,
    tenant_id VARCHAR(128),
    document_id UUID,
    document_version_id UUID,
    payload_json JSONB,
    created_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_document_versions_document_id ON document_versions (document_id);
CREATE INDEX IF NOT EXISTS idx_ingestion_jobs_status ON ingestion_jobs (status);
CREATE INDEX IF NOT EXISTS idx_extraction_artifacts_document_version ON extraction_artifacts (document_version_id, created_at);
CREATE INDEX IF NOT EXISTS idx_chunk_metadata_document_version ON chunk_metadata (document_version_id, chunk_index);
CREATE INDEX IF NOT EXISTS idx_chunks_document_version ON chunks (document_version_id, chunk_ordinal);
CREATE INDEX IF NOT EXISTS idx_legacy_chunks_metadata_document_id ON legacy_chunks_metadata (document_id, chunk_index);
CREATE INDEX IF NOT EXISTS idx_document_tenant ON documents (tenant_id);
CREATE INDEX IF NOT EXISTS idx_embeddings_manifest_document_version ON embeddings_manifest (document_version_id, created_at);
CREATE INDEX IF NOT EXISTS idx_audit_events_document_version ON audit_events (document_version_id, created_at);
CREATE INDEX IF NOT EXISTS idx_chunks_content_fts
    ON chunks
    USING GIN (to_tsvector('english', coalesce(content, '')));
CREATE INDEX IF NOT EXISTS idx_chunk_metadata_section_fts
    ON chunk_metadata
    USING GIN (to_tsvector('english', coalesce(section_title, '')));
