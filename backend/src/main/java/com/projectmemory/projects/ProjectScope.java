package com.projectmemory.projects;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class ProjectScope {
    private final JdbcTemplate jdbc;

    ProjectScope(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    void activate(UUID actorId, UUID projectId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A project query requires a database transaction.");
        }
        jdbc.queryForObject("SELECT set_config('project_memory.actor_id', ?, true)", String.class,
                actorId.toString());
        jdbc.queryForObject("SELECT set_config('project_memory.project_id', ?, true)", String.class,
                projectId.toString());
    }
}
