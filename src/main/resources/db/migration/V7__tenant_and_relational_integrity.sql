UPDATE documents
   SET tenant_id = 'default-tenant'
 WHERE tenant_id IS NULL OR btrim(tenant_id) = '';

ALTER TABLE documents
    ALTER COLUMN tenant_id SET NOT NULL;

ALTER TABLE document_versions ADD COLUMN tenant_id VARCHAR(128);
ALTER TABLE ingestion_jobs ADD COLUMN tenant_id VARCHAR(128);
ALTER TABLE ingestion_stage_runs ADD COLUMN tenant_id VARCHAR(128);
ALTER TABLE extraction_artifacts ADD COLUMN tenant_id VARCHAR(128);
ALTER TABLE chunks ADD COLUMN tenant_id VARCHAR(128);
ALTER TABLE chunk_metadata ADD COLUMN tenant_id VARCHAR(128);
ALTER TABLE embeddings_manifest ADD COLUMN tenant_id VARCHAR(128);

UPDATE document_versions child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id;

UPDATE ingestion_jobs child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id;

UPDATE ingestion_stage_runs child
   SET tenant_id = parent.tenant_id
  FROM ingestion_jobs parent
 WHERE child.ingestion_job_id = parent.id;

UPDATE extraction_artifacts child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id;

UPDATE chunks child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id;

UPDATE chunk_metadata child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id;

UPDATE embeddings_manifest child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id;

UPDATE audit_events child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id
   AND (child.tenant_id IS NULL OR child.tenant_id <> parent.tenant_id);

UPDATE retrieval_logs child
   SET tenant_id = parent.tenant_id
  FROM documents parent
 WHERE child.document_id = parent.id
   AND child.tenant_id <> parent.tenant_id;

UPDATE chunks child
   SET document_version_id = metadata.document_version_id,
       chunk_ordinal = COALESCE(child.chunk_ordinal, metadata.chunk_index)
  FROM chunk_metadata metadata
 WHERE child.chunk_id = metadata.chunk_id
   AND child.document_version_id IS NULL;

UPDATE chunks child
   SET document_version_id = parent.active_version_id
  FROM documents parent
 WHERE child.document_id = parent.id
   AND child.document_version_id IS NULL
   AND parent.active_version_id IS NOT NULL;

UPDATE documents document
   SET active_version_id = NULL,
       active_version = 0
 WHERE active_version_id IS NOT NULL
   AND NOT EXISTS (
       SELECT 1
         FROM document_versions version
        WHERE version.id = document.active_version_id
          AND version.document_id = document.id
   );

ALTER TABLE document_versions ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE ingestion_jobs ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE ingestion_stage_runs ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE extraction_artifacts ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE chunks ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE chunks ALTER COLUMN document_version_id SET NOT NULL;
ALTER TABLE chunks ALTER COLUMN chunk_ordinal SET NOT NULL;
ALTER TABLE chunk_metadata ALTER COLUMN tenant_id SET NOT NULL;
ALTER TABLE embeddings_manifest ALTER COLUMN tenant_id SET NOT NULL;

ALTER TABLE documents
    ADD CONSTRAINT uq_documents_id_tenant UNIQUE (id, tenant_id);

ALTER TABLE document_versions
    ADD CONSTRAINT uq_document_versions_id_document UNIQUE (id, document_id),
    ADD CONSTRAINT uq_document_versions_id_tenant UNIQUE (id, tenant_id),
    ADD CONSTRAINT uq_document_versions_identity UNIQUE (id, document_id, tenant_id),
    ADD CONSTRAINT fk_document_versions_document_tenant
        FOREIGN KEY (document_id, tenant_id) REFERENCES documents (id, tenant_id);

ALTER TABLE documents
    ADD CONSTRAINT fk_documents_active_version
        FOREIGN KEY (active_version_id, id)
        REFERENCES document_versions (id, document_id)
        DEFERRABLE INITIALLY DEFERRED;

ALTER TABLE ingestion_jobs
    ADD CONSTRAINT uq_ingestion_jobs_id_tenant UNIQUE (id, tenant_id),
    ADD CONSTRAINT fk_ingestion_jobs_version_document_tenant
        FOREIGN KEY (document_version_id, document_id, tenant_id)
        REFERENCES document_versions (id, document_id, tenant_id);

ALTER TABLE ingestion_stage_runs
    ADD CONSTRAINT fk_stage_runs_job_tenant
        FOREIGN KEY (ingestion_job_id, tenant_id)
        REFERENCES ingestion_jobs (id, tenant_id);

ALTER TABLE extraction_artifacts
    ADD CONSTRAINT uq_artifacts_version_type UNIQUE (document_version_id, artifact_type),
    ADD CONSTRAINT fk_artifacts_version_document_tenant
        FOREIGN KEY (document_version_id, document_id, tenant_id)
        REFERENCES document_versions (id, document_id, tenant_id);

ALTER TABLE chunks
    ADD CONSTRAINT uq_chunks_version_ordinal UNIQUE (document_version_id, chunk_ordinal),
    ADD CONSTRAINT uq_chunks_identity UNIQUE (chunk_id, document_version_id, document_id, tenant_id),
    ADD CONSTRAINT fk_chunks_version_document_tenant
        FOREIGN KEY (document_version_id, document_id, tenant_id)
        REFERENCES document_versions (id, document_id, tenant_id);

ALTER TABLE chunk_metadata
    ADD CONSTRAINT uq_chunk_metadata_version_index UNIQUE (document_version_id, chunk_index),
    ADD CONSTRAINT uq_chunk_metadata_chunk UNIQUE (chunk_id),
    ADD CONSTRAINT fk_chunk_metadata_chunk_identity
        FOREIGN KEY (chunk_id, document_version_id, document_id, tenant_id)
        REFERENCES chunks (chunk_id, document_version_id, document_id, tenant_id);

ALTER TABLE embeddings_manifest
    ADD CONSTRAINT uq_embeddings_manifest_version UNIQUE (document_version_id),
    ADD CONSTRAINT fk_manifest_version_document_tenant
        FOREIGN KEY (document_version_id, document_id, tenant_id)
        REFERENCES document_versions (id, document_id, tenant_id);

ALTER TABLE retrieval_logs
    ADD CONSTRAINT fk_retrieval_logs_version_document_tenant
        FOREIGN KEY (document_version_id, document_id, tenant_id)
        REFERENCES document_versions (id, document_id, tenant_id);

ALTER TABLE audit_events
    ADD CONSTRAINT fk_audit_events_document
        FOREIGN KEY (document_id) REFERENCES documents (id),
    ADD CONSTRAINT fk_audit_events_document_version
        FOREIGN KEY (document_version_id) REFERENCES document_versions (id);
