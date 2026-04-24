CREATE UNIQUE INDEX IF NOT EXISTS uq_ingestion_jobs_one_active_per_document
    ON ingestion_jobs (document_id)
    WHERE status IN ('QUEUED', 'RUNNING', 'RETRYING')
      AND deleted_at IS NULL;
