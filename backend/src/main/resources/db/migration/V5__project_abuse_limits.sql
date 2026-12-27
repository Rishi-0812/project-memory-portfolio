CREATE INDEX project_audit_events_actor_action_time_idx
    ON project_memory.project_audit_events (actor_id, action, occurred_at DESC);

-- Runtime code cannot SELECT audit rows. This narrowly scoped function counts
-- only the actor named by the current transaction context.
CREATE FUNCTION project_memory.my_recent_project_actions(action_prefix TEXT, since_time TIMESTAMPTZ)
RETURNS INTEGER LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, project_memory AS $$
    SELECT count(*)::integer FROM project_memory.project_audit_events e
    WHERE e.actor_id = project_memory.current_actor()
      AND left(e.action, length(action_prefix)) = action_prefix
      AND e.occurred_at >= since_time
$$;
REVOKE ALL ON FUNCTION project_memory.my_recent_project_actions(TEXT, TIMESTAMPTZ) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION project_memory.my_recent_project_actions(TEXT, TIMESTAMPTZ)
    TO project_memory_runtime;
