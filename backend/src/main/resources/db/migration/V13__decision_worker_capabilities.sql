-- The worker has no direct grants on jobs, chunks, suggestions, or evidence.
CREATE FUNCTION project_memory.expire_decision_jobs()
RETURNS INTEGER LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE affected INTEGER;
BEGIN
    UPDATE project_memory.decision_detection_jobs j SET status = 'CANCELLED',
        lease_token = NULL, lease_until = NULL, last_error_code = 'SOURCE_CHANGED',
        finished_at = clock_timestamp(), updated_at = clock_timestamp()
    FROM project_memory.documents d, project_memory.document_processing_jobs p
    WHERE j.document_id = d.id AND j.document_id = p.document_id
      AND j.status IN ('PENDING','PROCESSING')
      AND (d.status <> 'ACTIVE' OR p.status <> 'READY'
           OR p.processed_at IS DISTINCT FROM j.source_processed_at
           OR NOT EXISTS (SELECT 1 FROM project_memory.project_memberships m
                          WHERE m.project_id = j.project_id AND m.user_id = j.requested_by
                            AND m.role IN ('OWNER','MEMBER')));
    UPDATE project_memory.decision_detection_jobs SET status = 'FAILED',
        lease_token = NULL, lease_until = NULL, last_error_code = 'LEASE_EXPIRED',
        finished_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE status = 'PROCESSING' AND lease_until <= clock_timestamp()
      AND automatic_attempts >= 3;
    GET DIAGNOSTICS affected = ROW_COUNT;
    RETURN affected;
END
$$;

CREATE FUNCTION project_memory.claim_decision_job()
RETURNS TABLE(job_id UUID, project_id UUID, document_id UUID, lease_token UUID)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE selected_id UUID; selected_project UUID; selected_document UUID; token UUID;
BEGIN
    PERFORM project_memory.expire_decision_jobs();
    SELECT j.id, j.project_id, j.document_id
      INTO selected_id, selected_project, selected_document
    FROM project_memory.decision_detection_jobs j
    JOIN project_memory.documents d ON d.id = j.document_id AND d.project_id = j.project_id
    JOIN project_memory.document_processing_jobs p ON p.document_id = d.id
    WHERE d.status = 'ACTIVE' AND p.status = 'READY'
      AND p.processed_at = j.source_processed_at AND j.automatic_attempts < 3
      AND EXISTS (SELECT 1 FROM project_memory.project_memberships m
                  WHERE m.project_id = j.project_id AND m.user_id = j.requested_by
                    AND m.role IN ('OWNER','MEMBER'))
      AND ((j.status = 'PENDING' AND j.next_attempt_at <= clock_timestamp())
        OR (j.status = 'PROCESSING' AND j.lease_until <= clock_timestamp()))
    ORDER BY j.next_attempt_at, j.id FOR UPDATE OF j SKIP LOCKED LIMIT 1;
    IF selected_id IS NULL THEN RETURN; END IF;
    UPDATE project_memory.decision_detection_jobs j SET status = 'PROCESSING',
        automatic_attempts = automatic_attempts + 1, lease_token = gen_random_uuid(),
        lease_until = clock_timestamp() + INTERVAL '90 seconds', updated_at = clock_timestamp()
    WHERE j.id = selected_id RETURNING j.lease_token INTO token;
    RETURN QUERY SELECT selected_id, selected_project, selected_document, token;
END
$$;

CREATE FUNCTION project_memory.renew_decision_job(target_id UUID, token UUID)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    UPDATE project_memory.decision_detection_jobs j
    SET lease_until = clock_timestamp() + INTERVAL '90 seconds', updated_at = clock_timestamp()
    FROM project_memory.documents d, project_memory.document_processing_jobs p
    WHERE j.id = target_id AND j.lease_token = token AND j.status = 'PROCESSING'
      AND j.lease_until > clock_timestamp() AND d.id = j.document_id
      AND d.status = 'ACTIVE' AND p.document_id = d.id AND p.status = 'READY'
      AND p.processed_at = j.source_processed_at
      AND EXISTS (SELECT 1 FROM project_memory.project_memberships m
                  WHERE m.project_id = j.project_id AND m.user_id = j.requested_by
                    AND m.role IN ('OWNER','MEMBER'));
    RETURN FOUND;
END
$$;

CREATE FUNCTION project_memory.decision_job_chunks(target_id UUID, token UUID,
    after_ordinal INTEGER, max_rows INTEGER)
RETURNS TABLE(chunk_id UUID, ordinal INTEGER, page_number INTEGER, content TEXT)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    SELECT c.id, c.ordinal, c.page_number, c.content
    FROM project_memory.decision_detection_jobs j
    JOIN project_memory.documents d ON d.id = j.document_id
    JOIN project_memory.document_processing_jobs p ON p.document_id = d.id
    JOIN project_memory.document_chunks c ON c.document_id = d.id AND c.project_id = j.project_id
    WHERE j.id = target_id AND j.lease_token = token AND j.status = 'PROCESSING'
      AND j.lease_until > clock_timestamp() AND d.status = 'ACTIVE'
      AND p.status = 'READY' AND p.processed_at = j.source_processed_at
      AND EXISTS (SELECT 1 FROM project_memory.project_memberships m
                  WHERE m.project_id = j.project_id AND m.user_id = j.requested_by
                    AND m.role IN ('OWNER','MEMBER'))
      AND c.ordinal > after_ordinal
    ORDER BY c.ordinal LIMIT LEAST(GREATEST(max_rows, 0), 8)
$$;

CREATE FUNCTION project_memory.complete_decision_job(target_id UUID, token UUID, items JSONB)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE job project_memory.decision_detection_jobs%ROWTYPE;
    candidate JSONB; evidence JSONB; candidate_id UUID; source_id UUID;
    source_page INTEGER; source_quote TEXT; saved INTEGER := 0;
BEGIN
    IF items IS NULL OR jsonb_typeof(items) <> 'array' OR jsonb_array_length(items) > 16
       THEN RETURN FALSE; END IF;
    SELECT * INTO job FROM project_memory.decision_detection_jobs WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR job.status <> 'PROCESSING' OR job.lease_token IS DISTINCT FROM token
       OR job.lease_until <= clock_timestamp()
       OR NOT EXISTS (SELECT 1 FROM project_memory.documents d
                      JOIN project_memory.document_processing_jobs p ON p.document_id = d.id
                      WHERE d.id = job.document_id AND d.project_id = job.project_id
                        AND d.status = 'ACTIVE' AND p.status = 'READY'
                        AND p.processed_at = job.source_processed_at)
       OR NOT EXISTS (SELECT 1 FROM project_memory.project_memberships m
                      WHERE m.project_id = job.project_id AND m.user_id = job.requested_by
                        AND m.role IN ('OWNER','MEMBER'))
       THEN RETURN FALSE; END IF;
    FOR candidate IN SELECT value FROM jsonb_array_elements(items) LOOP
        IF jsonb_typeof(candidate) IS DISTINCT FROM 'object'
           OR length(candidate->>'title') IS NULL
           OR length(candidate->>'title') NOT BETWEEN 3 AND 160
           OR length(candidate->>'statement') IS NULL
           OR length(candidate->>'statement') NOT BETWEEN 10 AND 1200
           OR candidate->>'classification' IS NULL
           OR candidate->>'classification' NOT IN ('DECISION','UNCERTAIN')
           OR candidate->>'hash' IS NULL
           OR candidate->>'hash' !~ '^[0-9a-f]{64}$'
           OR jsonb_typeof(candidate->'evidence') IS DISTINCT FROM 'array'
           OR jsonb_array_length(candidate->'evidence') NOT BETWEEN 1 AND 3
           THEN RAISE EXCEPTION 'Invalid decision candidate'; END IF;
        FOR evidence IN SELECT value FROM jsonb_array_elements(candidate->'evidence') LOOP
            source_id := (evidence->>'chunkId')::UUID;
            source_page := (evidence->>'pageNumber')::INTEGER;
            source_quote := evidence->>'quote';
            IF source_quote IS NULL OR length(source_quote) NOT BETWEEN 8 AND 300
               OR NOT EXISTS (SELECT 1 FROM project_memory.document_chunks c
                              WHERE c.id = source_id AND c.document_id = job.document_id
                                AND c.project_id = job.project_id AND c.page_number = source_page
                                AND position(source_quote in c.content) > 0)
               THEN RAISE EXCEPTION 'Invalid decision evidence'; END IF;
        END LOOP;
        candidate_id := gen_random_uuid();
        INSERT INTO project_memory.decision_suggestions
            (id, project_id, job_id, document_id, title, statement, classification, candidate_hash)
        VALUES (candidate_id, job.project_id, job.id, job.document_id,
                candidate->>'title', candidate->>'statement',
                candidate->>'classification', candidate->>'hash')
        ON CONFLICT (job_id, candidate_hash) DO NOTHING;
        IF FOUND THEN
            saved := saved + 1;
            FOR evidence IN SELECT value FROM jsonb_array_elements(candidate->'evidence') LOOP
                INSERT INTO project_memory.decision_evidence
                    (id, project_id, suggestion_id, document_id, chunk_id, page_number, quote)
                VALUES (gen_random_uuid(), job.project_id, candidate_id, job.document_id,
                        (evidence->>'chunkId')::UUID, (evidence->>'pageNumber')::INTEGER,
                        evidence->>'quote');
            END LOOP;
        END IF;
    END LOOP;
    UPDATE project_memory.decision_detection_jobs SET status = 'COMPLETE',
        candidate_count = saved, lease_token = NULL, lease_until = NULL,
        last_error_code = NULL, finished_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE id = target_id;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.fail_decision_job(target_id UUID, token UUID,
    error_code VARCHAR(32), retryable BOOLEAN)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE job project_memory.decision_detection_jobs%ROWTYPE;
BEGIN
    IF error_code NOT IN ('OLLAMA_UNAVAILABLE','INVALID_RESPONSE','LIMIT_EXCEEDED',
                          'SOURCE_CHANGED','TIME_LIMIT','PROCESSING_ERROR') THEN RETURN FALSE; END IF;
    SELECT * INTO job FROM project_memory.decision_detection_jobs WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR job.status <> 'PROCESSING' OR job.lease_token IS DISTINCT FROM token
       OR job.lease_until <= clock_timestamp() THEN RETURN FALSE; END IF;
    UPDATE project_memory.decision_detection_jobs SET
        status = CASE WHEN retryable AND automatic_attempts < 3 THEN 'PENDING' ELSE 'FAILED' END,
        next_attempt_at = CASE WHEN retryable AND automatic_attempts < 3
            THEN clock_timestamp() + CASE WHEN automatic_attempts = 1 THEN INTERVAL '30 seconds'
                                          ELSE INTERVAL '2 minutes' END
            ELSE next_attempt_at END,
        lease_token = NULL, lease_until = NULL, last_error_code = error_code,
        finished_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE id = target_id;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.retry_decision_job(target_id UUID)
RETURNS VARCHAR(16) LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE job project_memory.decision_detection_jobs%ROWTYPE;
BEGIN
    SELECT * INTO job FROM project_memory.decision_detection_jobs WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR job.project_id IS DISTINCT FROM project_memory.current_project()
       OR (project_memory.current_project_role(job.project_id) IN ('OWNER','MEMBER')) IS NOT TRUE
       OR NOT EXISTS (SELECT 1 FROM project_memory.documents d
                      JOIN project_memory.document_processing_jobs p ON p.document_id = d.id
                      WHERE d.id = job.document_id AND d.status = 'ACTIVE'
                        AND p.status = 'READY' AND p.processed_at = job.source_processed_at)
       THEN RETURN 'UNAVAILABLE'; END IF;
    IF job.status <> 'FAILED' THEN RETURN 'NOT_FAILED'; END IF;
    IF job.manual_retries >= 2 THEN RETURN 'LIMIT'; END IF;
    IF job.finished_at > clock_timestamp() - INTERVAL '5 minutes' THEN RETURN 'COOLDOWN'; END IF;
    UPDATE project_memory.decision_detection_jobs SET status = 'PENDING',
        automatic_attempts = 0, manual_retries = manual_retries + 1,
        next_attempt_at = clock_timestamp(), last_error_code = NULL,
        finished_at = NULL, updated_at = clock_timestamp() WHERE id = target_id;
    RETURN 'QUEUED';
END
$$;

REVOKE ALL ON FUNCTION project_memory.expire_decision_jobs() FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.claim_decision_job() FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.renew_decision_job(UUID, UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.decision_job_chunks(UUID, UUID, INTEGER, INTEGER) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.complete_decision_job(UUID, UUID, JSONB) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.fail_decision_job(UUID, UUID, VARCHAR, BOOLEAN) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.retry_decision_job(UUID) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION project_memory.expire_decision_jobs() TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.claim_decision_job() TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.renew_decision_job(UUID, UUID) TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.decision_job_chunks(UUID, UUID, INTEGER, INTEGER)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.complete_decision_job(UUID, UUID, JSONB)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.fail_decision_job(UUID, UUID, VARCHAR, BOOLEAN)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.retry_decision_job(UUID) TO project_memory_runtime;
