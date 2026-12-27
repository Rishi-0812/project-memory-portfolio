CREATE TABLE project_memory.projects (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
    description VARCHAR(1000) NOT NULL DEFAULT '',
    created_by UUID NOT NULL REFERENCES project_memory.users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE project_memory.project_memberships (
    project_id UUID NOT NULL REFERENCES project_memory.projects(id),
    user_id UUID NOT NULL REFERENCES project_memory.users(id),
    role VARCHAR(6) NOT NULL CHECK (role IN ('OWNER', 'MEMBER', 'VIEWER')),
    joined_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (project_id, user_id)
);
CREATE INDEX project_memberships_user_idx ON project_memory.project_memberships (user_id, project_id);
CREATE INDEX project_memberships_owner_idx ON project_memory.project_memberships (project_id)
    WHERE role = 'OWNER';

CREATE TABLE project_memory.project_audit_events (
    id UUID PRIMARY KEY,
    actor_id UUID NOT NULL REFERENCES project_memory.users(id),
    project_id UUID,
    action VARCHAR(40) NOT NULL,
    target_id UUID,
    outcome VARCHAR(8) NOT NULL CHECK (outcome IN ('SUCCESS', 'DENIED')),
    request_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX project_audit_events_project_time_idx
    ON project_memory.project_audit_events (project_id, occurred_at DESC);

-- These accessors return NULL without transaction-local identity. Casting an
-- invalid value fails instead of falling back to a privileged identity.
CREATE FUNCTION project_memory.current_actor() RETURNS UUID LANGUAGE sql STABLE AS $$
    SELECT NULLIF(current_setting('project_memory.actor_id', true), '')::uuid
$$;
CREATE FUNCTION project_memory.current_project() RETURNS UUID LANGUAGE sql STABLE AS $$
    SELECT NULLIF(current_setting('project_memory.project_id', true), '')::uuid
$$;

-- SECURITY DEFINER avoids recursive membership-policy evaluation. The owner
-- is the migration role, never the pooled runtime role. No arbitrary actor ID
-- is accepted: the function reads only the current transaction's actor.
CREATE FUNCTION project_memory.current_project_role(target_project UUID) RETURNS VARCHAR(6)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    SELECT m.role FROM project_memory.project_memberships m
    WHERE m.project_id = target_project AND m.user_id = project_memory.current_actor()
$$;
CREATE FUNCTION project_memory.is_first_owner(target_project UUID, target_user UUID)
RETURNS BOOLEAN LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    SELECT EXISTS (
        SELECT 1 FROM project_memory.projects p
        WHERE p.id = target_project AND p.created_by = target_user
          AND target_user = project_memory.current_actor()
          AND NOT EXISTS (SELECT 1 FROM project_memory.project_memberships m
                          WHERE m.project_id = target_project)
    )
$$;
CREATE FUNCTION project_memory.my_project_ids() RETURNS TABLE(project_id UUID)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog, project_memory AS $$
    SELECT m.project_id FROM project_memory.project_memberships m
    WHERE m.user_id = project_memory.current_actor()
$$;

REVOKE ALL ON FUNCTION project_memory.current_project_role(UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.is_first_owner(UUID, UUID) FROM PUBLIC;
REVOKE ALL ON FUNCTION project_memory.my_project_ids() FROM PUBLIC;

ALTER TABLE project_memory.projects ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.projects FORCE ROW LEVEL SECURITY;
CREATE POLICY projects_read ON project_memory.projects FOR SELECT TO project_memory_runtime
    USING (id = project_memory.current_project()
           AND project_memory.current_project_role(id) IS NOT NULL);
CREATE POLICY projects_insert ON project_memory.projects FOR INSERT TO project_memory_runtime
    WITH CHECK (id = project_memory.current_project()
                AND created_by = project_memory.current_actor());
CREATE POLICY projects_update ON project_memory.projects FOR UPDATE TO project_memory_runtime
    USING (id = project_memory.current_project()
           AND project_memory.current_project_role(id) = 'OWNER')
    WITH CHECK (id = project_memory.current_project()
                AND project_memory.current_project_role(id) = 'OWNER');

ALTER TABLE project_memory.project_memberships ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.project_memberships FORCE ROW LEVEL SECURITY;
CREATE POLICY memberships_read ON project_memory.project_memberships FOR SELECT TO project_memory_runtime
    USING (project_id = project_memory.current_project()
           AND project_memory.current_project_role(project_id) IS NOT NULL);
CREATE POLICY memberships_insert ON project_memory.project_memberships FOR INSERT TO project_memory_runtime
    WITH CHECK (project_id = project_memory.current_project()
                AND (project_memory.current_project_role(project_id) = 'OWNER'
                     OR (user_id = project_memory.current_actor() AND role = 'OWNER'
                         AND project_memory.is_first_owner(project_id, user_id))));
CREATE POLICY memberships_update ON project_memory.project_memberships FOR UPDATE TO project_memory_runtime
    USING (project_id = project_memory.current_project()
           AND project_memory.current_project_role(project_id) = 'OWNER')
    WITH CHECK (project_id = project_memory.current_project()
                AND project_memory.current_project_role(project_id) = 'OWNER');
CREATE POLICY memberships_delete ON project_memory.project_memberships FOR DELETE TO project_memory_runtime
    USING (project_id = project_memory.current_project()
           AND project_memory.current_project_role(project_id) = 'OWNER');

ALTER TABLE project_memory.project_audit_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE project_memory.project_audit_events FORCE ROW LEVEL SECURITY;
CREATE POLICY audit_insert ON project_memory.project_audit_events FOR INSERT TO project_memory_runtime
    WITH CHECK (actor_id = project_memory.current_actor()
                AND (project_id IS NULL OR project_id = project_memory.current_project()));

GRANT USAGE ON SCHEMA project_memory TO project_memory_runtime;
GRANT SELECT, INSERT, UPDATE ON project_memory.users TO project_memory_runtime;
GRANT SELECT, INSERT, UPDATE ON project_memory.email_verification_tokens TO project_memory_runtime;
GRANT SELECT, INSERT, UPDATE ON project_memory.projects TO project_memory_runtime;
GRANT SELECT, INSERT, UPDATE, DELETE ON project_memory.project_memberships TO project_memory_runtime;
GRANT INSERT ON project_memory.project_audit_events TO project_memory_runtime;
GRANT EXECUTE ON FUNCTION project_memory.current_project_role(UUID) TO project_memory_runtime;
GRANT EXECUTE ON FUNCTION project_memory.is_first_owner(UUID, UUID) TO project_memory_runtime;
GRANT EXECUTE ON FUNCTION project_memory.my_project_ids() TO project_memory_runtime;
GRANT SELECT ON flyway_schema_history TO project_memory_runtime;
