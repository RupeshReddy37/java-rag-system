ALTER TABLE documents
    ADD COLUMN purge_lease_owner VARCHAR(256),
    ADD COLUMN purge_lease_expires_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_documents_expired_purge_lease
    ON documents (purge_lease_expires_at, id)
    WHERE deletion_requested_at IS NOT NULL AND deleted_at IS NULL;
