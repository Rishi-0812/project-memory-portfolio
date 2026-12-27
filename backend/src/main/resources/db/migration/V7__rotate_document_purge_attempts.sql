ALTER TABLE project_memory.documents ADD COLUMN purge_attempted_at TIMESTAMPTZ;

-- Sort never-tried rows first, then rotate failed attempts to the back.
CREATE OR REPLACE FUNCTION project_memory.pending_document_purges(max_rows INTEGER)
RETURNS TABLE(id UUID, storage_key VARCHAR(40))
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    SELECT d.id, d.storage_key FROM project_memory.documents d
    WHERE d.status = 'DELETION_PENDING'
    ORDER BY COALESCE(d.purge_attempted_at, d.deletion_requested_at), d.id
    LIMIT LEAST(GREATEST(max_rows, 0), 50)
$$;

CREATE FUNCTION project_memory.mark_document_purge_attempt(target_id UUID)
RETURNS VOID LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    UPDATE project_memory.documents SET purge_attempted_at = CURRENT_TIMESTAMP
    WHERE id = target_id AND status = 'DELETION_PENDING'
$$;
REVOKE ALL ON FUNCTION project_memory.mark_document_purge_attempt(UUID) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION project_memory.mark_document_purge_attempt(UUID) TO project_memory_runtime;
