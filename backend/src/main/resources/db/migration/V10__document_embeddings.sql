CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA project_memory;

-- A profile is deliberately versioned. Changing model weights, dimensions, or
-- query instructions requires a new profile and a fresh backfill.
CREATE TABLE project_memory.embedding_profiles (
    id VARCHAR(80) PRIMARY KEY,
    model_name VARCHAR(120) NOT NULL,
    model_digest VARCHAR(71) CHECK (model_digest ~ '^sha256:[0-9a-f]{64}$'),
    dimensions INTEGER NOT NULL CHECK (dimensions = 1024),
    active BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX one_active_embedding_profile ON project_memory.embedding_profiles(active) WHERE active;
INSERT INTO project_memory.embedding_profiles(id, model_name, dimensions, active)
VALUES ('qwen3-embedding-0.6b-1024-v1', 'qwen3-embedding:0.6b', 1024, TRUE);

CREATE TABLE project_memory.document_embedding_jobs (
    document_id UUID NOT NULL,
    project_id UUID NOT NULL,
    profile_id VARCHAR(80) NOT NULL REFERENCES project_memory.embedding_profiles(id),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED', 'CANCELLED')),
    automatic_attempts INTEGER NOT NULL DEFAULT 0 CHECK (automatic_attempts BETWEEN 0 AND 3),
    manual_retries INTEGER NOT NULL DEFAULT 0 CHECK (manual_retries BETWEEN 0 AND 2),
    lease_token UUID,
    lease_until TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error_code VARCHAR(32),
    processed_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (document_id, profile_id),
    UNIQUE (document_id, project_id, profile_id),
    FOREIGN KEY (document_id, project_id) REFERENCES project_memory.documents(id, project_id),
    CHECK ((status = 'PROCESSING') = (lease_token IS NOT NULL AND lease_until IS NOT NULL))
);
CREATE INDEX document_embedding_queue_idx ON project_memory.document_embedding_jobs
    (next_attempt_at, document_id) WHERE status IN ('PENDING', 'PROCESSING');

ALTER TABLE project_memory.document_chunks ADD CONSTRAINT document_chunks_identity_unique
    UNIQUE (id, document_id, project_id);
CREATE TABLE project_memory.chunk_embeddings (
    chunk_id UUID NOT NULL,
    document_id UUID NOT NULL,
    project_id UUID NOT NULL,
    profile_id VARCHAR(80) NOT NULL,
    embedding project_memory.vector(1024) NOT NULL,
    attempt_token UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (chunk_id, profile_id),
    FOREIGN KEY (chunk_id, document_id, project_id)
        REFERENCES project_memory.document_chunks(id, document_id, project_id) ON DELETE CASCADE,
    FOREIGN KEY (document_id, project_id, profile_id)
        REFERENCES project_memory.document_embedding_jobs(document_id, project_id, profile_id)
);
CREATE INDEX chunk_embeddings_project_profile_idx
    ON project_memory.chunk_embeddings(project_id, profile_id, document_id);

ALTER TABLE project_memory.document_embedding_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.document_embedding_jobs FORCE ROW LEVEL SECURITY;
CREATE POLICY document_embedding_jobs_read ON project_memory.document_embedding_jobs
    FOR SELECT TO project_memory_runtime USING (
        project_id = project_memory.current_project()
        AND project_memory.current_project_role(project_id) IS NOT NULL
        AND EXISTS (SELECT 1 FROM project_memory.documents d
                    WHERE d.id = document_id AND d.project_id = project_id AND d.status = 'ACTIVE')
    );
GRANT SELECT ON project_memory.document_embedding_jobs TO project_memory_runtime;
GRANT SELECT ON project_memory.embedding_profiles TO project_memory_runtime;

ALTER TABLE project_memory.chunk_embeddings ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.chunk_embeddings FORCE ROW LEVEL SECURITY;
CREATE POLICY chunk_embeddings_read ON project_memory.chunk_embeddings
    FOR SELECT TO project_memory_runtime USING (
        project_id = project_memory.current_project()
        AND project_memory.current_project_role(project_id) IS NOT NULL
        AND EXISTS (SELECT 1 FROM project_memory.documents d
                    WHERE d.id = document_id AND d.project_id = project_id AND d.status = 'ACTIVE')
        AND EXISTS (SELECT 1 FROM project_memory.document_processing_jobs p
                    WHERE p.document_id = document_id AND p.project_id = project_id AND p.status = 'READY')
        AND EXISTS (SELECT 1 FROM project_memory.document_embedding_jobs j
                    WHERE j.document_id = document_id AND j.project_id = project_id
                      AND j.profile_id = profile_id AND j.status = 'READY')
        AND EXISTS (SELECT 1 FROM project_memory.embedding_profiles m
                    WHERE m.id = profile_id AND m.active)
    );
GRANT SELECT ON project_memory.chunk_embeddings TO project_memory_runtime;

-- The text-completion function inserts chunks before setting its job READY.
-- This trigger therefore enqueues embedding work in that same transaction.
CREATE FUNCTION project_memory.enqueue_document_embeddings()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE selected_profile VARCHAR(80);
BEGIN
    IF NEW.status = 'READY' AND (TG_OP = 'INSERT' OR OLD.status IS DISTINCT FROM 'READY') THEN
        SELECT id INTO selected_profile FROM project_memory.embedding_profiles WHERE active;
        DELETE FROM project_memory.chunk_embeddings WHERE document_id = NEW.document_id;
        INSERT INTO project_memory.document_embedding_jobs(document_id, project_id, profile_id)
        VALUES (NEW.document_id, NEW.project_id, selected_profile)
        ON CONFLICT (document_id, profile_id) DO UPDATE SET
            status = 'PENDING', automatic_attempts = 0, lease_token = NULL, lease_until = NULL,
            next_attempt_at = clock_timestamp(), last_error_code = NULL,
            processed_at = NULL, updated_at = clock_timestamp();
    ELSIF NEW.status <> 'READY' AND OLD.status = 'READY' THEN
        UPDATE project_memory.document_embedding_jobs SET status = 'CANCELLED',
            lease_token = NULL, lease_until = NULL, updated_at = clock_timestamp()
        WHERE document_id = NEW.document_id;
        DELETE FROM project_memory.chunk_embeddings WHERE document_id = NEW.document_id;
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER document_text_embedding_transition
    AFTER UPDATE OF status ON project_memory.document_processing_jobs
    FOR EACH ROW EXECUTE FUNCTION project_memory.enqueue_document_embeddings();

CREATE FUNCTION project_memory.cancel_deleted_document_embeddings()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    IF NEW.status <> 'ACTIVE' AND OLD.status = 'ACTIVE' THEN
        UPDATE project_memory.document_embedding_jobs SET status = 'CANCELLED',
            lease_token = NULL, lease_until = NULL, updated_at = clock_timestamp()
        WHERE document_id = NEW.id;
        DELETE FROM project_memory.chunk_embeddings WHERE document_id = NEW.id;
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER document_embedding_deletion
    AFTER UPDATE OF status ON project_memory.documents
    FOR EACH ROW EXECUTE FUNCTION project_memory.cancel_deleted_document_embeddings();

-- Existing READY PDFs are backfilled without touching originals or old migrations.
INSERT INTO project_memory.document_embedding_jobs(document_id, project_id, profile_id)
SELECT d.id, d.project_id, m.id FROM project_memory.documents d
JOIN project_memory.document_processing_jobs p ON p.document_id = d.id
CROSS JOIN project_memory.embedding_profiles m
WHERE d.status = 'ACTIVE' AND p.status = 'READY' AND m.active;
