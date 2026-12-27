package com.projectmemory.auth;

import java.util.UUID;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insertUnverified(UUID id, String normalizedEmail, String passwordHash) {
        int inserted = jdbc.update(
                """
                INSERT INTO project_memory.users (id, email, password_hash)
                VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                id, normalizedEmail, passwordHash);
        return inserted == 1;
    }

    public Optional<UserState> lockByEmail(String normalizedEmail) {
        return jdbc.query(
                "SELECT id, email, email_verified FROM project_memory.users WHERE email = ? FOR UPDATE",
                (rs, row) -> new UserState((UUID) rs.getObject("id"), rs.getString("email"),
                        rs.getBoolean("email_verified")), normalizedEmail).stream().findFirst();
    }

    public Optional<UserState> lockById(UUID id) {
        return jdbc.query(
                "SELECT id, email, email_verified FROM project_memory.users WHERE id = ? FOR UPDATE",
                (rs, row) -> new UserState((UUID) rs.getObject("id"), rs.getString("email"),
                        rs.getBoolean("email_verified")), id).stream().findFirst();
    }

    public boolean markVerified(UUID id) {
        return jdbc.update("UPDATE project_memory.users SET email_verified = TRUE, updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ? AND email_verified = FALSE", id) == 1;
    }

    public Optional<LoginUser> findForLogin(String normalizedEmail) {
        return jdbc.query(
                "SELECT id, email, password_hash, email_verified FROM project_memory.users WHERE email = ?",
                (rs, row) -> new LoginUser((UUID) rs.getObject("id"), rs.getString("email"),
                        rs.getString("password_hash"), rs.getBoolean("email_verified")),
                normalizedEmail).stream().findFirst();
    }

    public record LoginUser(UUID id, String email, String passwordHash, boolean verified) {
    }

    public record UserState(UUID id, String email, boolean verified) {
    }
}
