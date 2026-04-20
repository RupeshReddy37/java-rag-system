CREATE OR REPLACE FUNCTION assign_document_tenant()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    resolved_tenant VARCHAR(128);
BEGIN
    SELECT tenant_id
      INTO resolved_tenant
      FROM documents
     WHERE id = NEW.document_id;

    IF resolved_tenant IS NULL THEN
        RAISE EXCEPTION 'Document % does not exist or has no tenant', NEW.document_id;
    END IF;

    NEW.tenant_id := resolved_tenant;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_document_versions_tenant
BEFORE INSERT OR UPDATE OF document_id, tenant_id ON document_versions
FOR EACH ROW EXECUTE FUNCTION assign_document_tenant();

CREATE TRIGGER trg_ingestion_jobs_tenant
BEFORE INSERT OR UPDATE OF document_id, tenant_id ON ingestion_jobs
FOR EACH ROW EXECUTE FUNCTION assign_document_tenant();

CREATE TRIGGER trg_extraction_artifacts_tenant
BEFORE INSERT OR UPDATE OF document_id, tenant_id ON extraction_artifacts
FOR EACH ROW EXECUTE FUNCTION assign_document_tenant();

CREATE TRIGGER trg_chunks_tenant
BEFORE INSERT OR UPDATE OF document_id, tenant_id ON chunks
FOR EACH ROW EXECUTE FUNCTION assign_document_tenant();

CREATE TRIGGER trg_chunk_metadata_tenant
BEFORE INSERT OR UPDATE OF document_id, tenant_id ON chunk_metadata
FOR EACH ROW EXECUTE FUNCTION assign_document_tenant();

CREATE TRIGGER trg_embeddings_manifest_tenant
BEFORE INSERT OR UPDATE OF document_id, tenant_id ON embeddings_manifest
FOR EACH ROW EXECUTE FUNCTION assign_document_tenant();

CREATE TRIGGER trg_retrieval_logs_tenant
BEFORE INSERT OR UPDATE OF document_id, tenant_id ON retrieval_logs
FOR EACH ROW EXECUTE FUNCTION assign_document_tenant();

CREATE OR REPLACE FUNCTION assign_job_tenant_and_epoch()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    SELECT tenant_id, execution_epoch
      INTO NEW.tenant_id, NEW.execution_epoch
      FROM ingestion_jobs
     WHERE id = NEW.ingestion_job_id;

    IF NEW.tenant_id IS NULL THEN
        RAISE EXCEPTION 'Ingestion job % does not exist or has no tenant', NEW.ingestion_job_id;
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_stage_runs_tenant_epoch
BEFORE INSERT OR UPDATE OF ingestion_job_id, tenant_id, execution_epoch ON ingestion_stage_runs
FOR EACH ROW EXECUTE FUNCTION assign_job_tenant_and_epoch();

CREATE OR REPLACE FUNCTION synchronize_document_access_tags()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    DELETE FROM document_access_tags WHERE document_id = NEW.id;

    INSERT INTO document_access_tags (document_id, tenant_id, access_tag)
    SELECT NEW.id, NEW.tenant_id, btrim(tag.value)
      FROM jsonb_array_elements_text(
          CASE
              WHEN jsonb_typeof(NEW.access_tags_json) = 'array' THEN NEW.access_tags_json
              ELSE '[]'::jsonb
          END
      ) AS tag(value)
     WHERE btrim(tag.value) <> ''
    ON CONFLICT (document_id, access_tag) DO NOTHING;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_documents_access_tags
AFTER INSERT OR UPDATE OF tenant_id, access_tags_json ON documents
FOR EACH ROW EXECUTE FUNCTION synchronize_document_access_tags();

CREATE OR REPLACE FUNCTION update_tenant_usage_from_documents()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP IN ('DELETE', 'UPDATE') AND OLD.deleted_at IS NULL THEN
        INSERT INTO tenant_usage (tenant_id, document_count, storage_bytes)
        VALUES (OLD.tenant_id, 0, 0)
        ON CONFLICT (tenant_id) DO UPDATE
        SET document_count = GREATEST(tenant_usage.document_count - 1, 0),
            storage_bytes = GREATEST(tenant_usage.storage_bytes - OLD.file_size, 0),
            row_version = tenant_usage.row_version + 1,
            updated_at = CURRENT_TIMESTAMP;
    END IF;

    IF TG_OP IN ('INSERT', 'UPDATE') AND NEW.deleted_at IS NULL THEN
        INSERT INTO tenant_usage (tenant_id, document_count, storage_bytes)
        VALUES (NEW.tenant_id, 1, NEW.file_size)
        ON CONFLICT (tenant_id) DO UPDATE
        SET document_count = tenant_usage.document_count + 1,
            storage_bytes = tenant_usage.storage_bytes + NEW.file_size,
            row_version = tenant_usage.row_version + 1,
            updated_at = CURRENT_TIMESTAMP;
    END IF;

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_documents_tenant_usage
AFTER INSERT OR DELETE OR UPDATE OF tenant_id, file_size, deleted_at ON documents
FOR EACH ROW EXECUTE FUNCTION update_tenant_usage_from_documents();

CREATE INDEX idx_documents_tenant_status_uploaded
    ON documents (tenant_id, status, uploaded_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_documents_retention_due
    ON documents (retention_until)
    WHERE retention_until IS NOT NULL AND deleted_at IS NULL;

CREATE INDEX idx_document_versions_tenant_document_status
    ON document_versions (tenant_id, document_id, status, version_number DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_document_versions_retention_due
    ON document_versions (retention_until)
    WHERE retention_until IS NOT NULL AND deleted_at IS NULL;

CREATE INDEX idx_ingestion_jobs_eligible
    ON ingestion_jobs (next_attempt_at, created_at, id)
    WHERE status IN ('QUEUED', 'RETRYING') AND deleted_at IS NULL;

CREATE INDEX idx_ingestion_jobs_stale_lease
    ON ingestion_jobs (lease_expires_at, id)
    WHERE status = 'RUNNING' AND deleted_at IS NULL;

CREATE INDEX idx_ingestion_jobs_tenant_status_created
    ON ingestion_jobs (tenant_id, status, created_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_stage_runs_tenant_job_started
    ON ingestion_stage_runs (tenant_id, ingestion_job_id, execution_epoch, started_at);

CREATE INDEX idx_artifacts_tenant_version_created
    ON extraction_artifacts (tenant_id, document_version_id, created_at)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_artifacts_expiry_due
    ON extraction_artifacts (expires_at)
    WHERE expires_at IS NOT NULL AND deleted_at IS NULL;

CREATE INDEX idx_chunks_tenant_version_ordinal
    ON chunks (tenant_id, document_version_id, chunk_ordinal);

CREATE INDEX idx_chunk_metadata_tenant_version_index
    ON chunk_metadata (tenant_id, document_version_id, chunk_index);

CREATE INDEX idx_manifest_tenant_version_created
    ON embeddings_manifest (tenant_id, document_version_id, created_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_document_access_tags_tenant_tag_document
    ON document_access_tags (tenant_id, access_tag, document_id);

CREATE INDEX idx_conversations_tenant_updated
    ON conversations (tenant_id, updated_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_conversations_expiry_due
    ON conversations (expires_at)
    WHERE expires_at IS NOT NULL AND deleted_at IS NULL;

CREATE INDEX idx_audit_events_tenant_created
    ON audit_events (tenant_id, created_at DESC);

CREATE INDEX idx_audit_events_retention_due
    ON audit_events (retention_until)
    WHERE retention_until IS NOT NULL;

CREATE INDEX idx_retrieval_logs_tenant_success_created
    ON retrieval_logs (tenant_id, success, created_at DESC);

CREATE INDEX idx_idempotency_active_lookup
    ON idempotency_records (tenant_id, operation, idempotency_key)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_idempotency_expiry_due
    ON idempotency_records (expires_at)
    WHERE deleted_at IS NULL;
