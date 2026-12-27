CREATE TABLE project_memory.documents (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project_memory.projects(id),
    original_filename VARCHAR(255) NOT NULL,
    storage_key VARCHAR(40) UNIQUE,
    content_type VARCHAR(32) NOT NULL DEFAULT 'application/pdf' CHECK (content_type = 'application/pdf'),
    size_bytes BIGINT NOT NULL CHECK (size_bytes >= 0),
    uploaded_by UUID NOT NULL REFERENCES project_memory.users(id),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'DELETION_PENDING', 'DELETED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deletion_requested_at TIMESTAMPTZ,
    deleted_at TIMESTAMPTZ,
    CHECK (storage_key IS NULL OR storage_key ~ '^[a-f0-9]{32}[.]pdf$'),
    CHECK ((status = 'ACTIVE' AND storage_key IS NOT NULL AND size_bytes > 0
            AND deletion_requested_at IS NULL AND deleted_at IS NULL)
        OR (status = 'DELETION_PENDING' AND storage_key IS NOT NULL
            AND deletion_requested_at IS NOT NULL AND deleted_at IS NULL)
        OR (status = 'DELETED' AND storage_key IS NULL AND size_bytes = 0
            AND deletion_requested_at IS NOT NULL AND deleted_at IS NOT NULL))
);
CREATE INDEX documents_project_created_idx
    ON project_memory.documents (project_id, created_at DESC, id) WHERE status = 'ACTIVE';
CREATE INDEX documents_purge_idx
    ON project_memory.documents (deletion_requested_at, id) WHERE status = 'DELETION_PENDING';

ALTER TABLE project_memory.documents ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.documents FORCE ROW LEVEL SECURITY;
CREATE POLICY documents_read ON project_memory.documents FOR SELECT TO project_memory_runtime
    USING (project_id = project_memory.current_project()
           AND (status = 'ACTIVE' AND project_memory.current_project_role(project_id) IS NOT NULL
                OR status = 'DELETION_PENDING'
                   AND project_memory.current_project_role(project_id) = 'OWNER'));
CREATE POLICY documents_insert ON project_memory.documents FOR INSERT TO project_memory_runtime
    WITH CHECK (project_id = project_memory.current_project()
                AND uploaded_by = project_memory.current_actor()
                AND project_memory.current_project_role(project_id) IN ('OWNER', 'MEMBER')
                AND status = 'ACTIVE');
CREATE POLICY documents_update ON project_memory.documents FOR UPDATE TO project_memory_runtime
    USING (status = 'ACTIVE' AND project_id = project_memory.current_project()
           AND project_memory.current_project_role(project_id) = 'OWNER')
    WITH CHECK (status = 'DELETION_PENDING' AND project_id = project_memory.current_project()
                AND project_memory.current_project_role(project_id) = 'OWNER');
GRANT SELECT, INSERT ON project_memory.documents TO project_memory_runtime;
GRANT UPDATE (status, deletion_requested_at) ON project_memory.documents TO project_memory_runtime;

-- Narrow maintenance capabilities: only pending files are exposed, and only
-- a pending row can be finalized. No general RLS bypass is granted to the pool.
CREATE FUNCTION project_memory.pending_document_purges(max_rows INTEGER)
RETURNS TABLE(id UUID, storage_key VARCHAR(40))
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    SELECT d.id, d.storage_key FROM project_memory.documents d
    WHERE d.status = 'DELETION_PENDING'
    ORDER BY d.deletion_requested_at, d.id LIMIT LEAST(GREATEST(max_rows, 0), 50)
$$;
CREATE FUNCTION project_memory.finish_document_purge(target_id UUID)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    UPDATE project_memory.documents SET status = 'DELETED', storage_key = NULL,
        original_filename = '[deleted]', size_bytes = 0, deleted_at = CURRENT_TIMESTAMP
    WHERE id = target_id AND status = 'DELETION_PENDING';
    RETURN FOUND;
END
$$;
REVOKE ALL ON FUNCTION project_memory.pending_document_purges(INTEGER) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.finish_document_purge(UUID) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION project_memory.pending_document_purges(INTEGER) TO project_memory_runtime;
GRANT EXECUTE ON FUNCTION project_memory.finish_document_purge(UUID) TO project_memory_runtime;
