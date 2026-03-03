ALTER TABLE ingestion_jobs
    ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMPTZ;

UPDATE ingestion_jobs
   SET next_attempt_at = COALESCE(next_attempt_at, created_at)
 WHERE status IN ('QUEUED', 'RETRYING');
