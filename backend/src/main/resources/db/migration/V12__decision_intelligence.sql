CREATE TABLE project_memory.decision_detection_jobs (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    document_id UUID NOT NULL,
    requested_by UUID NOT NULL REFERENCES project_memory.users(id),
    source_processed_at TIMESTAMPTZ NOT NULL,
    extraction_profile VARCHAR(100) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','PROCESSING','COMPLETE','FAILED','CANCELLED')),
    automatic_attempts INTEGER NOT NULL DEFAULT 0 CHECK (automatic_attempts BETWEEN 0 AND 3),
    manual_retries INTEGER NOT NULL DEFAULT 0 CHECK (manual_retries BETWEEN 0 AND 2),
    lease_token UUID,
    lease_until TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error_code VARCHAR(32),
    candidate_count INTEGER NOT NULL DEFAULT 0 CHECK (candidate_count >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (document_id, project_id) REFERENCES project_memory.documents(id, project_id),
    UNIQUE (document_id, source_processed_at, extraction_profile),
    UNIQUE (id, project_id),
    CHECK ((status = 'PROCESSING') = (lease_token IS NOT NULL AND lease_until IS NOT NULL))
);
CREATE INDEX decision_detection_queue ON project_memory.decision_detection_jobs(next_attempt_at, id)
    WHERE status IN ('PENDING','PROCESSING');

CREATE TABLE project_memory.decision_suggestions (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    job_id UUID NOT NULL,
    document_id UUID NOT NULL,
    title VARCHAR(160) NOT NULL CHECK (length(btrim(title)) BETWEEN 3 AND 160),
    statement VARCHAR(1200) NOT NULL CHECK (length(btrim(statement)) BETWEEN 10 AND 1200),
    classification VARCHAR(12) NOT NULL CHECK (classification IN ('DECISION','UNCERTAIN')),
    candidate_hash VARCHAR(64) NOT NULL CHECK (candidate_hash ~ '^[0-9a-f]{64}$'),
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','APPROVED','REJECTED','STALE')),
    reviewed_title VARCHAR(160),
    reviewed_statement VARCHAR(1200),
    reviewed_by UUID REFERENCES project_memory.users(id),
    reviewed_at TIMESTAMPTZ,
    rejection_reason VARCHAR(500),
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (document_id, project_id) REFERENCES project_memory.documents(id, project_id),
    FOREIGN KEY (job_id, project_id) REFERENCES project_memory.decision_detection_jobs(id, project_id),
    UNIQUE (job_id, candidate_hash),
    UNIQUE (id, project_id)
);
CREATE INDEX decision_suggestions_project_state ON project_memory.decision_suggestions
    (project_id, status, created_at DESC);

CREATE TABLE project_memory.decisions (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project_memory.projects(id),
    title VARCHAR(160) NOT NULL CHECK (length(btrim(title)) BETWEEN 3 AND 160),
    statement VARCHAR(1200) NOT NULL CHECK (length(btrim(statement)) BETWEEN 10 AND 1200),
    origin VARCHAR(12) NOT NULL CHECK (origin IN ('SUGGESTION','MANUAL')),
    suggestion_id UUID,
    created_by UUID NOT NULL REFERENCES project_memory.users(id),
    status VARCHAR(12) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUPERSEDED')),
    supersedes_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    superseded_at TIMESTAMPTZ,
    UNIQUE (id, project_id),
    FOREIGN KEY (suggestion_id, project_id) REFERENCES project_memory.decision_suggestions(id, project_id),
    FOREIGN KEY (supersedes_id, project_id) REFERENCES project_memory.decisions(id, project_id),
    CHECK (supersedes_id IS NULL OR supersedes_id <> id),
    CHECK ((origin = 'SUGGESTION') = (suggestion_id IS NOT NULL))
);
CREATE UNIQUE INDEX one_decision_per_suggestion ON project_memory.decisions(suggestion_id)
    WHERE suggestion_id IS NOT NULL;
CREATE UNIQUE INDEX one_replacement_per_decision ON project_memory.decisions(supersedes_id)
    WHERE supersedes_id IS NOT NULL;
CREATE INDEX decisions_project_state ON project_memory.decisions(project_id, status, created_at DESC);

-- A historical reference survives source deletion, but its private quote does not.
-- chunk_id is intentionally not a foreign key: extraction deletes old chunks.
CREATE TABLE project_memory.decision_evidence (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    suggestion_id UUID,
    decision_id UUID,
    document_id UUID NOT NULL,
    chunk_id UUID NOT NULL,
    page_number INTEGER NOT NULL CHECK (page_number > 0),
    quote VARCHAR(300),
    source_state VARCHAR(12) NOT NULL DEFAULT 'AVAILABLE'
        CHECK (source_state IN ('AVAILABLE','UNAVAILABLE')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (document_id, project_id) REFERENCES project_memory.documents(id, project_id),
    FOREIGN KEY (suggestion_id, project_id) REFERENCES project_memory.decision_suggestions(id, project_id),
    FOREIGN KEY (decision_id, project_id) REFERENCES project_memory.decisions(id, project_id),
    CHECK ((suggestion_id IS NOT NULL) <> (decision_id IS NOT NULL)),
    CHECK ((source_state = 'UNAVAILABLE') = (quote IS NULL))
);
CREATE INDEX decision_evidence_document ON project_memory.decision_evidence(document_id);
CREATE INDEX decision_evidence_suggestion ON project_memory.decision_evidence(suggestion_id);
CREATE INDEX decision_evidence_decision ON project_memory.decision_evidence(decision_id);

ALTER TABLE project_memory.decision_detection_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.decision_detection_jobs FORCE ROW LEVEL SECURITY;
CREATE POLICY decision_jobs_read ON project_memory.decision_detection_jobs
    FOR SELECT TO project_memory_runtime USING
    (project_id = project_memory.current_project()
     AND project_memory.current_project_role(project_id) IS NOT NULL);
CREATE POLICY decision_jobs_insert ON project_memory.decision_detection_jobs
    FOR INSERT TO project_memory_runtime WITH CHECK
    (project_id = project_memory.current_project()
     AND requested_by = project_memory.current_actor()
     AND project_memory.current_project_role(project_id) IN ('OWNER','MEMBER')
     AND status = 'PENDING' AND automatic_attempts = 0 AND manual_retries = 0
     AND EXISTS (SELECT 1 FROM project_memory.documents d
                 JOIN project_memory.document_processing_jobs p ON p.document_id = d.id
                 WHERE d.id = decision_detection_jobs.document_id
                   AND d.project_id = decision_detection_jobs.project_id
                   AND d.status = 'ACTIVE' AND p.status = 'READY'
                   AND p.processed_at = decision_detection_jobs.source_processed_at));
GRANT SELECT, INSERT ON project_memory.decision_detection_jobs TO project_memory_runtime;

ALTER TABLE project_memory.decision_suggestions ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.decision_suggestions FORCE ROW LEVEL SECURITY;
CREATE POLICY decision_suggestions_read ON project_memory.decision_suggestions
    FOR SELECT TO project_memory_runtime USING
    (project_id = project_memory.current_project()
     AND project_memory.current_project_role(project_id) IS NOT NULL);
CREATE POLICY decision_suggestions_review ON project_memory.decision_suggestions
    FOR UPDATE TO project_memory_runtime USING
    (project_id = project_memory.current_project() AND status = 'PENDING'
     AND project_memory.current_project_role(project_id) IN ('OWNER','MEMBER'))
    WITH CHECK (project_id = project_memory.current_project()
     AND status IN ('APPROVED','REJECTED')
     AND reviewed_by = project_memory.current_actor()
     AND project_memory.current_project_role(project_id) IN ('OWNER','MEMBER'));
GRANT SELECT, UPDATE (status, reviewed_title, reviewed_statement, reviewed_by,
    reviewed_at, rejection_reason, version) ON project_memory.decision_suggestions
    TO project_memory_runtime;

ALTER TABLE project_memory.decisions ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.decisions FORCE ROW LEVEL SECURITY;
CREATE POLICY decisions_read ON project_memory.decisions
    FOR SELECT TO project_memory_runtime USING
    (project_id = project_memory.current_project()
     AND project_memory.current_project_role(project_id) IS NOT NULL);
CREATE POLICY decisions_insert ON project_memory.decisions
    FOR INSERT TO project_memory_runtime WITH CHECK
    (project_id = project_memory.current_project()
     AND created_by = project_memory.current_actor()
     AND project_memory.current_project_role(project_id) IN ('OWNER','MEMBER'));
CREATE POLICY decisions_supersede ON project_memory.decisions
    FOR UPDATE TO project_memory_runtime USING
    (project_id = project_memory.current_project() AND status = 'ACTIVE'
     AND project_memory.current_project_role(project_id) IN ('OWNER','MEMBER'))
    WITH CHECK (project_id = project_memory.current_project() AND status = 'SUPERSEDED'
     AND project_memory.current_project_role(project_id) IN ('OWNER','MEMBER'));
GRANT SELECT, INSERT, UPDATE (status, superseded_at) ON project_memory.decisions TO project_memory_runtime;

ALTER TABLE project_memory.decision_evidence ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.decision_evidence FORCE ROW LEVEL SECURITY;
CREATE POLICY decision_evidence_read ON project_memory.decision_evidence
    FOR SELECT TO project_memory_runtime USING
    (project_id = project_memory.current_project()
     AND project_memory.current_project_role(project_id) IS NOT NULL);
CREATE POLICY decision_evidence_insert ON project_memory.decision_evidence
    FOR INSERT TO project_memory_runtime WITH CHECK
    (project_id = project_memory.current_project()
     AND project_memory.current_project_role(project_id) IN ('OWNER','MEMBER')
     AND source_state = 'AVAILABLE' AND quote IS NOT NULL
     AND EXISTS (SELECT 1 FROM project_memory.document_chunks c
                 JOIN project_memory.documents d ON d.id = c.document_id
                 JOIN project_memory.document_processing_jobs p ON p.document_id = d.id
                 WHERE c.id = decision_evidence.chunk_id
                   AND c.document_id = decision_evidence.document_id
                   AND c.project_id = decision_evidence.project_id
                   AND c.page_number = decision_evidence.page_number
                   AND position(decision_evidence.quote in c.content) > 0
                   AND d.status = 'ACTIVE' AND p.status = 'READY'));
GRANT SELECT, INSERT ON project_memory.decision_evidence TO project_memory_runtime;

-- Source removal scrubs private excerpts even from approved history.
CREATE FUNCTION project_memory.invalidate_decision_evidence()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    IF OLD.status = 'READY' AND (NEW.status <> 'READY'
        OR OLD.processed_at IS DISTINCT FROM NEW.processed_at) THEN
        UPDATE project_memory.decision_evidence SET quote = NULL, source_state = 'UNAVAILABLE'
        WHERE document_id = NEW.document_id;
        UPDATE project_memory.decision_suggestions SET
            status = CASE WHEN status = 'PENDING' THEN 'STALE' ELSE status END,
            title = 'Source unavailable', statement = 'Suggestion source was removed.',
            reviewed_title = NULL, reviewed_statement = NULL,
            rejection_reason = NULL, version = version + 1
        WHERE id IN (SELECT suggestion_id FROM project_memory.decision_evidence
                     WHERE document_id = NEW.document_id AND suggestion_id IS NOT NULL);
    END IF;
    RETURN NEW;
END
$$;
-- Documents use id, while processing jobs use document_id.
CREATE FUNCTION project_memory.invalidate_decisions_on_document_delete()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    IF OLD.status = 'ACTIVE' AND NEW.status <> 'ACTIVE' THEN
        UPDATE project_memory.decision_evidence SET quote = NULL, source_state = 'UNAVAILABLE'
        WHERE document_id = NEW.id;
        UPDATE project_memory.decision_suggestions SET
            status = CASE WHEN status = 'PENDING' THEN 'STALE' ELSE status END,
            title = 'Source unavailable', statement = 'Suggestion source was removed.',
            reviewed_title = NULL, reviewed_statement = NULL,
            rejection_reason = NULL, version = version + 1
        WHERE id IN (SELECT suggestion_id FROM project_memory.decision_evidence
                     WHERE document_id = NEW.id AND suggestion_id IS NOT NULL);
        UPDATE project_memory.decision_detection_jobs SET status = 'CANCELLED',
            lease_token = NULL, lease_until = NULL, updated_at = clock_timestamp()
        WHERE document_id = NEW.id AND status IN ('PENDING','PROCESSING');
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER decision_document_removed AFTER UPDATE OF status ON project_memory.documents
    FOR EACH ROW EXECUTE FUNCTION project_memory.invalidate_decisions_on_document_delete();
CREATE TRIGGER decision_text_invalidated AFTER UPDATE OF status, processed_at
    ON project_memory.document_processing_jobs
    FOR EACH ROW EXECUTE FUNCTION project_memory.invalidate_decision_evidence();
