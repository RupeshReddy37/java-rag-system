ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS documents_sha256_hash_key;

ALTER TABLE documents
    DROP CONSTRAINT IF EXISTS uk_documents_sha256_hash;

ALTER TABLE documents
    ADD CONSTRAINT uq_documents_tenant_hash UNIQUE (tenant_id, sha256_hash);
