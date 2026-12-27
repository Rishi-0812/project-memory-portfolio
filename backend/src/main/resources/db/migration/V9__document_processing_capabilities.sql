-- The worker login has no direct tenant-table privileges. Each capability
-- checks document state and a short, unguessable lease before changing data.
CREATE FUNCTION project_memory.claim_document_processing()
RETURNS TABLE(document_id UUID, project_id UUID, storage_key VARCHAR(40), lease_token UUID)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    RETURN QUERY
    WITH candidate AS (
        SELECT d.id FROM project_memory.documents d
        JOIN project_memory.document_processing_jobs j ON j.document_id = d.id
        WHERE d.status = 'ACTIVE'
          AND j.automatic_attempts < 3
          AND (j.status = 'PENDING' AND j.next_attempt_at <= clock_timestamp()
               OR j.status = 'PROCESSING' AND j.lease_until < clock_timestamp())
        ORDER BY j.next_attempt_at, d.id
        FOR UPDATE OF d SKIP LOCKED LIMIT 1
    ), claimed AS (
        UPDATE project_memory.document_processing_jobs j
        SET status = 'PROCESSING', automatic_attempts = j.automatic_attempts + 1,
            lease_token = gen_random_uuid(),
            lease_until = clock_timestamp() + INTERVAL '90 seconds',
            started_at = clock_timestamp(), updated_at = clock_timestamp()
        FROM candidate c WHERE j.document_id = c.id AND j.automatic_attempts < 3
          AND ((j.status = 'PENDING' AND j.next_attempt_at <= clock_timestamp())
               OR (j.status = 'PROCESSING' AND j.lease_until < clock_timestamp()))
        RETURNING j.document_id, j.project_id, j.lease_token
    )
    SELECT c.document_id, c.project_id, d.storage_key, c.lease_token
    FROM claimed c JOIN project_memory.documents d ON d.id = c.document_id;
END
$$;

CREATE FUNCTION project_memory.expire_document_processing()
RETURNS INTEGER LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE affected INTEGER;
BEGIN
    UPDATE project_memory.document_processing_jobs
    SET status = 'FAILED', lease_token = NULL, lease_until = NULL,
        last_error_code = 'TIME_LIMIT', processed_at = clock_timestamp(),
        updated_at = clock_timestamp()
    WHERE status = 'PROCESSING' AND lease_until < clock_timestamp()
      AND automatic_attempts >= 3;
    GET DIAGNOSTICS affected = ROW_COUNT;
    RETURN affected;
END
$$;

CREATE FUNCTION project_memory.renew_document_processing(target_id UUID, token UUID)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    UPDATE project_memory.document_processing_jobs j
    SET lease_until = clock_timestamp() + INTERVAL '90 seconds', updated_at = clock_timestamp()
    FROM project_memory.documents d
    WHERE j.document_id = target_id AND j.lease_token = token
      AND j.status = 'PROCESSING' AND j.lease_until > clock_timestamp()
      AND d.id = j.document_id AND d.status = 'ACTIVE';
    RETURN FOUND;
END
$$;

CREATE FUNCTION project_memory.complete_document_processing(target_id UUID, token UUID, chunks JSONB)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE
    parent project_memory.documents%ROWTYPE;
    job project_memory.document_processing_jobs%ROWTYPE;
    item JSONB;
    expected_ordinal INTEGER := 0;
    previous_page INTEGER := 0;
BEGIN
    IF chunks IS NULL OR jsonb_typeof(chunks) <> 'array' OR jsonb_array_length(chunks) > 2000 THEN
        RAISE EXCEPTION 'Invalid processing output';
    END IF;
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'ACTIVE' THEN RETURN FALSE; END IF;
    SELECT * INTO job FROM project_memory.document_processing_jobs
    WHERE document_id = target_id FOR UPDATE;
    IF NOT FOUND OR job.status <> 'PROCESSING' OR job.lease_token IS DISTINCT FROM token
       OR job.lease_until <= clock_timestamp() THEN RETURN FALSE; END IF;

    -- A stale attempt never removes chunks saved by a newer attempt.
    DELETE FROM project_memory.document_chunks WHERE document_id = target_id;
    FOR item IN SELECT value FROM jsonb_array_elements(chunks) LOOP
        IF (item->>'ordinal')::INTEGER <> expected_ordinal
           OR (item->>'pageNumber')::INTEGER < previous_page
           OR (item->>'pageNumber')::INTEGER < 1
           OR (item->>'startOffset')::INTEGER < 0
           OR (item->>'endOffset')::INTEGER <= (item->>'startOffset')::INTEGER
           OR length(item->>'content') <> (item->>'endOffset')::INTEGER - (item->>'startOffset')::INTEGER
           OR length(item->>'content') > 2000 THEN
            RAISE EXCEPTION 'Invalid processing output';
        END IF;
        INSERT INTO project_memory.document_chunks
            (id, document_id, project_id, ordinal, page_number, start_offset, end_offset, content)
        VALUES (gen_random_uuid(), target_id, parent.project_id,
                expected_ordinal, (item->>'pageNumber')::INTEGER,
                (item->>'startOffset')::INTEGER, (item->>'endOffset')::INTEGER, item->>'content');
        previous_page := (item->>'pageNumber')::INTEGER;
        expected_ordinal := expected_ordinal + 1;
    END LOOP;
    UPDATE project_memory.document_processing_jobs
    SET status = CASE WHEN expected_ordinal = 0 THEN 'NO_TEXT' ELSE 'READY' END,
        lease_token = NULL, lease_until = NULL, last_error_code = NULL,
        processed_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE document_id = target_id;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.fail_document_processing(
    target_id UUID, token UUID, error_code VARCHAR(32), retryable BOOLEAN)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE
    parent project_memory.documents%ROWTYPE;
    job project_memory.document_processing_jobs%ROWTYPE;
BEGIN
    IF error_code NOT IN ('STORAGE_UNAVAILABLE', 'INVALID_PDF', 'LIMIT_EXCEEDED',
                          'PROCESSING_ERROR', 'TIME_LIMIT') THEN
        RAISE EXCEPTION 'Invalid processing error code';
    END IF;
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'ACTIVE' THEN RETURN FALSE; END IF;
    SELECT * INTO job FROM project_memory.document_processing_jobs
    WHERE document_id = target_id FOR UPDATE;
    IF NOT FOUND OR job.status <> 'PROCESSING' OR job.lease_token IS DISTINCT FROM token
       OR job.lease_until <= clock_timestamp() THEN RETURN FALSE; END IF;
    DELETE FROM project_memory.document_chunks WHERE document_id = target_id;
    UPDATE project_memory.document_processing_jobs
    SET status = CASE WHEN retryable AND automatic_attempts < 3 THEN 'PENDING' ELSE 'FAILED' END,
        next_attempt_at = CASE WHEN retryable AND automatic_attempts < 3
            THEN clock_timestamp() + CASE WHEN automatic_attempts = 1
                THEN INTERVAL '30 seconds' ELSE INTERVAL '2 minutes' END
            ELSE next_attempt_at END,
        lease_token = NULL, lease_until = NULL, last_error_code = error_code,
        processed_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE document_id = target_id;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.cancel_document_processing(target_id UUID)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE parent project_memory.documents%ROWTYPE;
BEGIN
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'DELETION_PENDING'
       OR parent.project_id IS DISTINCT FROM project_memory.current_project()
       OR project_memory.current_project_role(parent.project_id) IS DISTINCT FROM 'OWNER' THEN RETURN FALSE; END IF;
    UPDATE project_memory.document_processing_jobs
    SET status = 'CANCELLED', lease_token = NULL, lease_until = NULL,
        last_error_code = NULL, updated_at = clock_timestamp()
    WHERE document_id = target_id;
    DELETE FROM project_memory.document_chunks WHERE document_id = target_id;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.retry_document_processing(target_id UUID)
RETURNS VARCHAR(16) LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE
    parent project_memory.documents%ROWTYPE;
    job project_memory.document_processing_jobs%ROWTYPE;
BEGIN
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'ACTIVE'
       OR parent.project_id IS DISTINCT FROM project_memory.current_project()
       OR (project_memory.current_project_role(parent.project_id) IN ('OWNER', 'MEMBER')) IS NOT TRUE
       THEN RETURN 'UNAVAILABLE'; END IF;
    SELECT * INTO job FROM project_memory.document_processing_jobs
    WHERE document_id = target_id FOR UPDATE;
    IF NOT FOUND OR job.status <> 'FAILED' THEN RETURN 'NOT_FAILED'; END IF;
    IF job.manual_retries >= 2 THEN RETURN 'LIMIT'; END IF;
    IF job.processed_at > clock_timestamp() - INTERVAL '5 minutes' THEN RETURN 'COOLDOWN'; END IF;
    UPDATE project_memory.document_processing_jobs
    SET status = 'PENDING', automatic_attempts = 0, manual_retries = manual_retries + 1,
        next_attempt_at = clock_timestamp(), last_error_code = NULL,
        processed_at = NULL, updated_at = clock_timestamp()
    WHERE document_id = target_id;
    RETURN 'QUEUED';
END
$$;

REVOKE ALL ON FUNCTION project_memory.claim_document_processing() FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.expire_document_processing() FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.renew_document_processing(UUID, UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.complete_document_processing(UUID, UUID, JSONB) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.fail_document_processing(UUID, UUID, VARCHAR, BOOLEAN) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.cancel_document_processing(UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.retry_document_processing(UUID) FROM PUBLIC;
GRANT USAGE ON SCHEMA project_memory TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.claim_document_processing() TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.expire_document_processing() TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.renew_document_processing(UUID, UUID) TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.complete_document_processing(UUID, UUID, JSONB) TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.fail_document_processing(UUID, UUID, VARCHAR, BOOLEAN) TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.cancel_document_processing(UUID) TO project_memory_runtime;
GRANT EXECUTE ON FUNCTION project_memory.retry_document_processing(UUID) TO project_memory_runtime;
