DO $$
DECLARE
    protected_table TEXT;
    protected_tables TEXT[] := ARRAY[
        'documents',
        'document_versions',
        'ingestion_jobs',
        'ingestion_stage_runs',
        'extraction_artifacts',
        'chunks',
        'chunk_metadata',
        'embeddings_manifest',
        'document_access_tags',
        'conversations',
        'audit_events',
        'retrieval_logs',
        'tenant_usage',
        'idempotency_records'
    ];
BEGIN
    FOREACH protected_table IN ARRAY protected_tables LOOP
        EXECUTE format('DROP POLICY IF EXISTS tenant_isolation ON %I', protected_table);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I ' ||
            'USING (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')) ' ||
            'WITH CHECK (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), ''''))',
            protected_table);
    END LOOP;
END
$$;
