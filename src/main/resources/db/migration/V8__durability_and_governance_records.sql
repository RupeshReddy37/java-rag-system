ALTER TABLE documents
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN retention_until TIMESTAMPTZ,
    ADD COLUMN deletion_requested_at TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE document_versions
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN retired_at TIMESTAMPTZ,
    ADD COLUMN retention_until TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE ingestion_jobs
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN lease_owner VARCHAR(256),
    ADD COLUMN lease_expires_at TIMESTAMPTZ,
    ADD COLUMN heartbeat_at TIMESTAMPTZ,
    ADD COLUMN execution_epoch BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN failure_code VARCHAR(128),
    ADD COLUMN retention_until TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE ingestion_stage_runs
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN execution_epoch BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN retention_until TIMESTAMPTZ;

ALTER TABLE extraction_artifacts
    ADD COLUMN expires_at TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE embeddings_manifest
    ADD COLUMN retention_until TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE conversations
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN expires_at TIMESTAMPTZ,
    ADD COLUMN deletion_requested_at TIMESTAMPTZ,
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE audit_events
    ADD COLUMN retention_until TIMESTAMPTZ;

WITH ranked AS (
    SELECT id,
           row_number() OVER (
               PARTITION BY ingestion_job_id, stage
               ORDER BY started_at NULLS LAST, id
           ) AS calculated_epoch
      FROM ingestion_stage_runs
)
UPDATE ingestion_stage_runs target
   SET execution_epoch = ranked.calculated_epoch
  FROM ranked
 WHERE target.id = ranked.id;

UPDATE ingestion_jobs job
   SET execution_epoch = GREATEST(
       job.attempt_count::BIGINT,
       COALESCE((
           SELECT max(stage.execution_epoch)
             FROM ingestion_stage_runs stage
            WHERE stage.ingestion_job_id = job.id
       ), 0)
   );

ALTER TABLE ingestion_stage_runs
    ADD CONSTRAINT uq_stage_runs_execution_stage
        UNIQUE (ingestion_job_id, execution_epoch, stage);

CREATE TABLE document_access_tags (
    document_id UUID NOT NULL,
    tenant_id VARCHAR(128) NOT NULL,
    access_tag VARCHAR(256) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (document_id, access_tag),
    CONSTRAINT ck_document_access_tags_not_blank CHECK (btrim(access_tag) <> ''),
    CONSTRAINT fk_document_access_tags_document_tenant
        FOREIGN KEY (document_id, tenant_id)
        REFERENCES documents (id, tenant_id)
        ON DELETE CASCADE
);

INSERT INTO document_access_tags (document_id, tenant_id, access_tag)
SELECT document.id,
       document.tenant_id,
       btrim(tag.value)
  FROM documents document
 CROSS JOIN LATERAL jsonb_array_elements_text(
     CASE
         WHEN jsonb_typeof(document.access_tags_json) = 'array' THEN document.access_tags_json
         ELSE '[]'::jsonb
     END
 ) AS tag(value)
 WHERE btrim(tag.value) <> ''
ON CONFLICT (document_id, access_tag) DO NOTHING;

CREATE TABLE tenant_usage (
    tenant_id VARCHAR(128) PRIMARY KEY,
    document_count BIGINT NOT NULL DEFAULT 0,
    storage_bytes BIGINT NOT NULL DEFAULT 0,
    reserved_document_count BIGINT NOT NULL DEFAULT 0,
    reserved_storage_bytes BIGINT NOT NULL DEFAULT 0,
    row_version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_tenant_usage_non_negative CHECK (
        document_count >= 0
        AND storage_bytes >= 0
        AND reserved_document_count >= 0
        AND reserved_storage_bytes >= 0
    )
);

INSERT INTO tenant_usage (tenant_id, document_count, storage_bytes)
SELECT tenant_id,
       count(*),
       COALESCE(sum(file_size), 0)
  FROM documents
 WHERE deleted_at IS NULL
 GROUP BY tenant_id
ON CONFLICT (tenant_id) DO UPDATE
SET document_count = EXCLUDED.document_count,
    storage_bytes = EXCLUDED.storage_bytes,
    updated_at = CURRENT_TIMESTAMP;

CREATE TABLE idempotency_records (
    id UUID PRIMARY KEY,
    tenant_id VARCHAR(128) NOT NULL,
    idempotency_key VARCHAR(256) NOT NULL,
    operation VARCHAR(128) NOT NULL,
    request_hash VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    resource_id UUID,
    response_json JSONB,
    locked_until TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    row_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_idempotency_tenant_operation_key
        UNIQUE (tenant_id, operation, idempotency_key)
);
