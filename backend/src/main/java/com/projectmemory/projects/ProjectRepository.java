package com.projectmemory.projects;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.OffsetDateTime;
import java.time.Instant;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class ProjectRepository {
    private final JdbcTemplate jdbc;

    ProjectRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    void lockActor(UUID actor) {
        jdbc.query("SELECT id FROM project_memory.users WHERE id = ? FOR UPDATE",
                (rs, row) -> (UUID) rs.getObject(1), actor);
    }

    int recentActions(String prefix, Instant since) {
        return jdbc.queryForObject("SELECT project_memory.my_recent_project_actions(?, ?)",
                Integer.class, prefix, OffsetDateTime.ofInstant(since, ZoneOffset.UTC));
    }

    void insert(UUID id, String name, String description, UUID actor) {
        jdbc.update("INSERT INTO project_memory.projects (id, name, description, created_by) VALUES (?, ?, ?, ?)",
                id, name, description, actor);
    }

    boolean addMember(UUID projectId, UUID userId, ProjectRole role) {
        return jdbc.update("INSERT INTO project_memory.project_memberships (project_id, user_id, role) "
                + "VALUES (?, ?, ?) ON CONFLICT DO NOTHING", projectId, userId, role.name()) == 1;
    }

    List<UUID> myProjectIds() {
        return jdbc.query("SELECT project_id FROM project_memory.my_project_ids() ORDER BY project_id",
                (rs, row) -> (UUID) rs.getObject(1));
    }

    Optional<ProjectView> find(UUID id) {
        return jdbc.query("SELECT p.id, p.name, p.description, p.created_at, p.updated_at, "
                + "m.role FROM project_memory.projects p "
                + "JOIN project_memory.project_memberships m ON m.project_id = p.id "
                + "AND m.user_id = project_memory.current_actor() WHERE p.id = ?",
                (rs, row) -> new ProjectView((UUID) rs.getObject("id"), rs.getString("name"),
                        rs.getString("description"), ProjectRole.valueOf(rs.getString("role")),
                        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()),
                id).stream().findFirst();
    }

    Optional<ProjectRole> role(UUID projectId, UUID actor) {
        return jdbc.query("SELECT role FROM project_memory.project_memberships "
                + "WHERE project_id = ? AND user_id = ?",
                (rs, row) -> ProjectRole.valueOf(rs.getString(1)), projectId, actor).stream().findFirst();
    }

    boolean lockProject(UUID projectId) {
        return !jdbc.query("SELECT id FROM project_memory.projects WHERE id = ? FOR UPDATE",
                (rs, row) -> (UUID) rs.getObject(1), projectId).isEmpty();
    }

    boolean update(UUID projectId, String name, String description) {
        return jdbc.update("UPDATE project_memory.projects SET name = ?, description = ?, "
                + "updated_at = CURRENT_TIMESTAMP WHERE id = ?", name, description, projectId) == 1;
    }

    List<MemberView> members(UUID projectId) {
        return jdbc.query("SELECT m.user_id, u.email, m.role, m.joined_at "
                + "FROM project_memory.project_memberships m JOIN project_memory.users u ON u.id = m.user_id "
                + "WHERE m.project_id = ? ORDER BY m.joined_at, m.user_id",
                (rs, row) -> new MemberView((UUID) rs.getObject("user_id"), rs.getString("email"),
                        ProjectRole.valueOf(rs.getString("role")), rs.getTimestamp("joined_at").toInstant()),
                projectId);
    }

    Optional<UUID> verifiedUserId(String normalizedEmail) {
        return jdbc.query("SELECT id FROM project_memory.users WHERE email = ? AND email_verified = TRUE",
                (rs, row) -> (UUID) rs.getObject(1), normalizedEmail).stream().findFirst();
    }

    Optional<ProjectRole> memberRole(UUID projectId, UUID userId) {
        return role(projectId, userId);
    }

    int owners(UUID projectId) {
        return jdbc.queryForObject("SELECT count(*) FROM project_memory.project_memberships "
                + "WHERE project_id = ? AND role = 'OWNER'", Integer.class, projectId);
    }

    boolean changeRole(UUID projectId, UUID userId, ProjectRole role) {
        return jdbc.update("UPDATE project_memory.project_memberships SET role = ? WHERE project_id = ? AND user_id = ?",
                role.name(), projectId, userId) == 1;
    }

    boolean remove(UUID projectId, UUID userId) {
        return jdbc.update("DELETE FROM project_memory.project_memberships WHERE project_id = ? AND user_id = ?",
                projectId, userId) == 1;
    }

    void audit(UUID actor, UUID projectId, String action, UUID target, String outcome) {
        jdbc.update("INSERT INTO project_memory.project_audit_events "
                + "(id, actor_id, project_id, action, target_id, outcome, request_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), actor, projectId,
                action, target, outcome, UUID.randomUUID());
    }
}
