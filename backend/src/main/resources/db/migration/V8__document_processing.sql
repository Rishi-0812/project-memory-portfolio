ALTER TABLE project_memory.documents ADD CONSTRAINT documents_id_project_unique UNIQUE (id, project_id);

CREATE TABLE project_memory.document_processing_jobs (
    document_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'NO_TEXT', 'FAILED', 'CANCELLED')),
    automatic_attempts INTEGER NOT NULL DEFAULT 0 CHECK (automatic_attempts BETWEEN 0 AND 3),
    manual_retries INTEGER NOT NULL DEFAULT 0 CHECK (manual_retries BETWEEN 0 AND 2),
    lease_token UUID,
    lease_until TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error_code VARCHAR(32),
    started_at TIMESTAMPTZ,
    processed_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (document_id, project_id)
        REFERENCES project_memory.documents(id, project_id),
    CHECK ((status = 'PROCESSING') = (lease_token IS NOT NULL AND lease_until IS NOT NULL))
);
CREATE INDEX document_processing_queue_idx ON project_memory.document_processing_jobs
    (next_attempt_at, document_id) WHERE status IN ('PENDING', 'PROCESSING');

CREATE TABLE project_memory.document_chunks (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL,
    project_id UUID NOT NULL,
    ordinal INTEGER NOT NULL CHECK (ordinal >= 0),
    page_number INTEGER NOT NULL CHECK (page_number >= 1),
    start_offset INTEGER NOT NULL CHECK (start_offset >= 0),
    end_offset INTEGER NOT NULL CHECK (end_offset > start_offset),
    content TEXT NOT NULL CHECK (length(content) BETWEEN 1 AND 2000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (document_id, project_id)
        REFERENCES project_memory.documents(id, project_id),
    UNIQUE (document_id, ordinal)
);
CREATE INDEX document_chunks_project_document_idx
    ON project_memory.document_chunks(project_id, document_id, ordinal);

ALTER TABLE project_memory.document_processing_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.document_processing_jobs FORCE ROW LEVEL SECURITY;
CREATE POLICY document_processing_read ON project_memory.document_processing_jobs
    FOR SELECT TO project_memory_runtime USING (
        project_id = project_memory.current_project()
        AND project_memory.current_project_role(project_id) IS NOT NULL
        AND EXISTS (SELECT 1 FROM project_memory.documents d
                    WHERE d.id = document_id AND d.project_id = project_id AND d.status = 'ACTIVE')
    );
CREATE POLICY document_processing_insert ON project_memory.document_processing_jobs
    FOR INSERT TO project_memory_runtime WITH CHECK (
        project_id = project_memory.current_project()
        AND status = 'PENDING' AND automatic_attempts = 0 AND manual_retries = 0
        AND project_memory.current_project_role(project_id) IN ('OWNER', 'MEMBER')
        AND EXISTS (SELECT 1 FROM project_memory.documents d
                    WHERE d.id = document_id AND d.project_id = project_id AND d.status = 'ACTIVE'
                      AND d.uploaded_by = project_memory.current_actor())
    );
GRANT SELECT, INSERT ON project_memory.document_processing_jobs TO project_memory_runtime;

ALTER TABLE project_memory.document_chunks ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.document_chunks FORCE ROW LEVEL SECURITY;
CREATE POLICY document_chunks_read ON project_memory.document_chunks
    FOR SELECT TO project_memory_runtime USING (
        project_id = project_memory.current_project()
        AND project_memory.current_project_role(project_id) IS NOT NULL
        AND EXISTS (SELECT 1 FROM project_memory.document_processing_jobs j
                    WHERE j.document_id = document_id AND j.project_id = project_id
                      AND j.status = 'READY')
        AND EXISTS (SELECT 1 FROM project_memory.documents d
                    WHERE d.id = document_id AND d.project_id = project_id AND d.status = 'ACTIVE')
    );
GRANT SELECT ON project_memory.document_chunks TO project_memory_runtime;

-- Documents uploaded before this migration also need durable processing work.
INSERT INTO project_memory.document_processing_jobs(document_id, project_id)
SELECT id, project_id FROM project_memory.documents WHERE status = 'ACTIVE';
