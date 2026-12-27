-- Worker credentials have no direct document, chunk, job, or vector table grants.
CREATE FUNCTION project_memory.bind_embedding_digest(
    target_id UUID, target_profile VARCHAR(80), token UUID, digest VARCHAR(71))
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    IF digest !~ '^sha256:[0-9a-f]{64}$' THEN RETURN FALSE; END IF;
    UPDATE project_memory.embedding_profiles SET model_digest = digest
    WHERE id = target_profile AND active AND (model_digest IS NULL OR model_digest = digest)
      AND EXISTS (SELECT 1 FROM project_memory.document_embedding_jobs j
                  JOIN project_memory.documents d ON d.id = j.document_id
                  WHERE j.document_id = target_id AND j.profile_id = target_profile
                    AND j.lease_token = token AND j.status = 'PROCESSING'
                    AND j.lease_until > clock_timestamp() AND d.status = 'ACTIVE');
    RETURN FOUND;
END
$$;

CREATE FUNCTION project_memory.expire_embedding_jobs()
RETURNS INTEGER LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE affected INTEGER;
BEGIN
    UPDATE project_memory.document_embedding_jobs SET status = 'FAILED',
        lease_token = NULL, lease_until = NULL, last_error_code = 'LEASE_EXPIRED',
        processed_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE status = 'PROCESSING' AND lease_until < clock_timestamp() AND automatic_attempts >= 3;
    GET DIAGNOSTICS affected = ROW_COUNT;
    DELETE FROM project_memory.chunk_embeddings e
    USING project_memory.document_embedding_jobs j
    WHERE e.document_id = j.document_id AND e.profile_id = j.profile_id
      AND j.status = 'FAILED' AND j.last_error_code = 'LEASE_EXPIRED';
    RETURN affected;
END
$$;

CREATE FUNCTION project_memory.claim_embedding_job()
RETURNS TABLE(document_id UUID, project_id UUID, profile_id VARCHAR(80), lease_token UUID)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE target_id UUID; target_project UUID; target_profile VARCHAR(80); new_token UUID;
BEGIN
    PERFORM project_memory.expire_embedding_jobs();
    SELECT j.document_id, j.project_id, j.profile_id
      INTO target_id, target_project, target_profile
    FROM project_memory.document_embedding_jobs j
    JOIN project_memory.documents d ON d.id = j.document_id AND d.project_id = j.project_id
    JOIN project_memory.document_processing_jobs p ON p.document_id = j.document_id
    JOIN project_memory.embedding_profiles m ON m.id = j.profile_id
    WHERE d.status = 'ACTIVE' AND p.status = 'READY' AND m.active
      AND j.automatic_attempts < 3
      AND ((j.status = 'PENDING' AND j.next_attempt_at <= clock_timestamp())
        OR (j.status = 'PROCESSING' AND j.lease_until < clock_timestamp()))
    ORDER BY j.next_attempt_at, j.document_id
    FOR UPDATE OF d SKIP LOCKED LIMIT 1;
    IF target_id IS NULL THEN RETURN; END IF;
    UPDATE project_memory.document_embedding_jobs j SET status = 'PROCESSING',
        automatic_attempts = j.automatic_attempts + 1,
        lease_token = gen_random_uuid(), lease_until = clock_timestamp() + INTERVAL '90 seconds',
        updated_at = clock_timestamp()
    WHERE j.document_id = target_id AND j.profile_id = target_profile
    RETURNING j.lease_token INTO new_token;
    DELETE FROM project_memory.chunk_embeddings e
    WHERE e.document_id = target_id AND e.profile_id = target_profile;
    RETURN QUERY SELECT target_id, target_project, target_profile, new_token;
END
$$;

CREATE FUNCTION project_memory.renew_embedding_job(target_id UUID, target_profile VARCHAR(80), token UUID)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
BEGIN
    UPDATE project_memory.document_embedding_jobs j
    SET lease_until = clock_timestamp() + INTERVAL '90 seconds', updated_at = clock_timestamp()
    FROM project_memory.documents d, project_memory.document_processing_jobs p,
         project_memory.embedding_profiles m
    WHERE j.document_id = target_id AND j.profile_id = target_profile
      AND j.lease_token = token AND j.status = 'PROCESSING' AND j.lease_until > clock_timestamp()
      AND d.id = j.document_id AND d.status = 'ACTIVE'
      AND p.document_id = j.document_id AND p.status = 'READY'
      AND m.id = j.profile_id AND m.active;
    RETURN FOUND;
END
$$;

CREATE FUNCTION project_memory.embedding_job_chunks(
    target_id UUID, target_profile VARCHAR(80), token UUID, after_ordinal INTEGER, max_rows INTEGER)
RETURNS TABLE(chunk_id UUID, ordinal INTEGER, content TEXT)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    SELECT c.id, c.ordinal, c.content FROM project_memory.document_chunks c
    JOIN project_memory.document_embedding_jobs j ON j.document_id = c.document_id
        AND j.project_id = c.project_id AND j.profile_id = target_profile
    JOIN project_memory.documents d ON d.id = j.document_id
    JOIN project_memory.document_processing_jobs p ON p.document_id = j.document_id
    JOIN project_memory.embedding_profiles m ON m.id = j.profile_id
    WHERE c.document_id = target_id AND c.ordinal > after_ordinal
      AND j.lease_token = token AND j.lease_until > clock_timestamp()
      AND j.status = 'PROCESSING' AND d.status = 'ACTIVE' AND p.status = 'READY' AND m.active
    ORDER BY c.ordinal LIMIT LEAST(GREATEST(max_rows, 0), 8)
$$;

CREATE FUNCTION project_memory.write_embedding_batch(
    target_id UUID, target_profile VARCHAR(80), token UUID, items JSONB)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE parent project_memory.documents%ROWTYPE;
    job project_memory.document_embedding_jobs%ROWTYPE;
    item JSONB; item_id UUID; candidate project_memory.vector(1024);
BEGIN
    IF items IS NULL OR jsonb_typeof(items) <> 'array'
       OR jsonb_array_length(items) NOT BETWEEN 1 AND 8 THEN RETURN FALSE; END IF;
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'ACTIVE' THEN RETURN FALSE; END IF;
    SELECT * INTO job FROM project_memory.document_embedding_jobs
    WHERE document_id = target_id AND profile_id = target_profile FOR UPDATE;
    IF NOT FOUND OR job.status <> 'PROCESSING' OR job.lease_token IS DISTINCT FROM token
       OR job.lease_until <= clock_timestamp()
       OR NOT EXISTS (SELECT 1 FROM project_memory.document_processing_jobs p
                      WHERE p.document_id = target_id AND p.status = 'READY')
       OR NOT EXISTS (SELECT 1 FROM project_memory.embedding_profiles m
                      WHERE m.id = target_profile AND m.active AND m.model_digest IS NOT NULL)
       THEN RETURN FALSE; END IF;
    FOR item IN SELECT value FROM jsonb_array_elements(items) LOOP
        item_id := (item->>'chunkId')::UUID;
        candidate := (item->>'embedding')::project_memory.vector(1024);
        IF project_memory.vector_norm(candidate) = 0
           OR NOT EXISTS (SELECT 1 FROM project_memory.document_chunks c
                          WHERE c.id = item_id AND c.document_id = target_id
                            AND c.project_id = parent.project_id) THEN RETURN FALSE; END IF;
        INSERT INTO project_memory.chunk_embeddings
            (chunk_id, document_id, project_id, profile_id, embedding, attempt_token)
        VALUES (item_id, target_id, parent.project_id, target_profile, candidate, token)
        ON CONFLICT (chunk_id, profile_id) DO UPDATE
            SET embedding = EXCLUDED.embedding, attempt_token = token, created_at = clock_timestamp();
    END LOOP;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.complete_embedding_job(target_id UUID, target_profile VARCHAR(80), token UUID)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE parent project_memory.documents%ROWTYPE;
    job project_memory.document_embedding_jobs%ROWTYPE;
    source_count INTEGER; saved_count INTEGER;
BEGIN
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'ACTIVE' THEN RETURN FALSE; END IF;
    SELECT * INTO job FROM project_memory.document_embedding_jobs
    WHERE document_id = target_id AND profile_id = target_profile FOR UPDATE;
    IF NOT FOUND OR job.status <> 'PROCESSING' OR job.lease_token IS DISTINCT FROM token
       OR job.lease_until <= clock_timestamp()
       OR NOT EXISTS (SELECT 1 FROM project_memory.document_processing_jobs p
                      WHERE p.document_id = target_id AND p.status = 'READY')
       OR NOT EXISTS (SELECT 1 FROM project_memory.embedding_profiles m
                      WHERE m.id = target_profile AND m.active AND m.model_digest IS NOT NULL)
       THEN RETURN FALSE; END IF;
    SELECT count(*) INTO source_count FROM project_memory.document_chunks WHERE document_id = target_id;
    SELECT count(*) INTO saved_count FROM project_memory.chunk_embeddings
    WHERE document_id = target_id AND profile_id = target_profile AND attempt_token = token;
    IF source_count = 0 OR saved_count <> source_count THEN RETURN FALSE; END IF;
    UPDATE project_memory.document_embedding_jobs SET status = 'READY',
        lease_token = NULL, lease_until = NULL, last_error_code = NULL,
        processed_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE document_id = target_id AND profile_id = target_profile;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.fail_embedding_job(
    target_id UUID, target_profile VARCHAR(80), token UUID, error_code VARCHAR(32), retryable BOOLEAN)
RETURNS BOOLEAN LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE parent project_memory.documents%ROWTYPE;
    job project_memory.document_embedding_jobs%ROWTYPE;
BEGIN
    IF error_code NOT IN ('OLLAMA_UNAVAILABLE', 'INVALID_RESPONSE', 'MODEL_MISMATCH',
                          'EMBEDDING_ERROR', 'TIME_LIMIT') THEN RETURN FALSE; END IF;
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'ACTIVE' THEN RETURN FALSE; END IF;
    SELECT * INTO job FROM project_memory.document_embedding_jobs
    WHERE document_id = target_id AND profile_id = target_profile FOR UPDATE;
    IF NOT FOUND OR job.status <> 'PROCESSING' OR job.lease_token IS DISTINCT FROM token
       OR job.lease_until <= clock_timestamp() THEN RETURN FALSE; END IF;
    DELETE FROM project_memory.chunk_embeddings
    WHERE document_id = target_id AND profile_id = target_profile;
    UPDATE project_memory.document_embedding_jobs
    SET status = CASE WHEN retryable AND automatic_attempts < 3 THEN 'PENDING' ELSE 'FAILED' END,
        next_attempt_at = CASE WHEN retryable AND automatic_attempts < 3
            THEN clock_timestamp() + CASE WHEN automatic_attempts = 1
                THEN INTERVAL '30 seconds' ELSE INTERVAL '2 minutes' END
            ELSE next_attempt_at END,
        lease_token = NULL, lease_until = NULL, last_error_code = error_code,
        processed_at = clock_timestamp(), updated_at = clock_timestamp()
    WHERE document_id = target_id AND profile_id = target_profile;
    RETURN TRUE;
END
$$;

CREATE FUNCTION project_memory.retry_embedding_job(target_id UUID)
RETURNS VARCHAR(16) LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
DECLARE parent project_memory.documents%ROWTYPE;
    job project_memory.document_embedding_jobs%ROWTYPE;
BEGIN
    SELECT * INTO parent FROM project_memory.documents WHERE id = target_id FOR UPDATE;
    IF NOT FOUND OR parent.status <> 'ACTIVE'
       OR parent.project_id IS DISTINCT FROM project_memory.current_project()
       OR (project_memory.current_project_role(parent.project_id) IN ('OWNER', 'MEMBER')) IS NOT TRUE
       THEN RETURN 'UNAVAILABLE'; END IF;
    SELECT * INTO job FROM project_memory.document_embedding_jobs
    WHERE document_id = target_id AND profile_id =
        (SELECT id FROM project_memory.embedding_profiles WHERE active) FOR UPDATE;
    IF NOT FOUND OR job.status <> 'FAILED' THEN RETURN 'NOT_FAILED'; END IF;
    IF job.manual_retries >= 2 THEN RETURN 'LIMIT'; END IF;
    IF job.processed_at > clock_timestamp() - INTERVAL '5 minutes' THEN RETURN 'COOLDOWN'; END IF;
    DELETE FROM project_memory.chunk_embeddings
    WHERE document_id = target_id AND profile_id = job.profile_id;
    UPDATE project_memory.document_embedding_jobs SET status = 'PENDING', automatic_attempts = 0,
        manual_retries = manual_retries + 1, next_attempt_at = clock_timestamp(),
        last_error_code = NULL, processed_at = NULL, updated_at = clock_timestamp()
    WHERE document_id = target_id AND profile_id = job.profile_id;
    RETURN 'QUEUED';
END
$$;

REVOKE ALL ON FUNCTION project_memory.bind_embedding_digest(UUID, VARCHAR, UUID, VARCHAR) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.expire_embedding_jobs() FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.claim_embedding_job() FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.renew_embedding_job(UUID, VARCHAR, UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.embedding_job_chunks(UUID, VARCHAR, UUID, INTEGER, INTEGER) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.write_embedding_batch(UUID, VARCHAR, UUID, JSONB) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.complete_embedding_job(UUID, VARCHAR, UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.fail_embedding_job(UUID, VARCHAR, UUID, VARCHAR, BOOLEAN) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.retry_embedding_job(UUID) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION project_memory.bind_embedding_digest(UUID, VARCHAR, UUID, VARCHAR)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.expire_embedding_jobs() TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.claim_embedding_job() TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.renew_embedding_job(UUID, VARCHAR, UUID) TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.embedding_job_chunks(UUID, VARCHAR, UUID, INTEGER, INTEGER)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.write_embedding_batch(UUID, VARCHAR, UUID, JSONB)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.complete_embedding_job(UUID, VARCHAR, UUID)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.fail_embedding_job(UUID, VARCHAR, UUID, VARCHAR, BOOLEAN)
    TO project_memory_worker;
GRANT EXECUTE ON FUNCTION project_memory.retry_embedding_job(UUID) TO project_memory_runtime;
