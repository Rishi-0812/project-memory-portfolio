package com.projectmemory.auth;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class VerificationTokenRepository {

    private final JdbcTemplate jdbc;

    public VerificationTokenRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID userId, String hash, Instant now, Instant expiry) {
        jdbc.update("INSERT INTO project_memory.email_verification_tokens "
                + "(id, user_id, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, hash, utc(now), utc(expiry));
    }

    public Optional<UUID> findUserId(String hash) {
        return jdbc.query("SELECT user_id FROM project_memory.email_verification_tokens WHERE token_hash = ?",
                (rs, row) -> (UUID) rs.getObject(1), hash).stream().findFirst();
    }

    public Optional<TokenState> lockByHash(String hash) {
        return jdbc.query("SELECT user_id, expires_at, consumed_at, revoked_at "
                + "FROM project_memory.email_verification_tokens WHERE token_hash = ? FOR UPDATE",
                (rs, row) -> new TokenState((UUID) rs.getObject("user_id"),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("consumed_at") == null ? null : rs.getTimestamp("consumed_at").toInstant(),
                        rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant()),
                hash).stream().findFirst();
    }

    public Optional<Instant> latestCreatedAt(UUID userId) {
        return jdbc.query("SELECT created_at FROM project_memory.email_verification_tokens "
                + "WHERE user_id = ? ORDER BY created_at DESC LIMIT 1",
                (rs, row) -> rs.getTimestamp(1).toInstant(), userId).stream().findFirst();
    }

    public void revokeOutstanding(UUID userId, Instant now) {
        jdbc.update("UPDATE project_memory.email_verification_tokens SET revoked_at = ? "
                + "WHERE user_id = ? AND consumed_at IS NULL AND revoked_at IS NULL", utc(now), userId);
    }

    public boolean consume(String hash, Instant now) {
        return jdbc.update("UPDATE project_memory.email_verification_tokens SET consumed_at = ? "
                + "WHERE token_hash = ? AND consumed_at IS NULL AND revoked_at IS NULL AND expires_at > ?",
                utc(now), hash, utc(now)) == 1;
    }

    private OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    public record TokenState(UUID userId, Instant expiresAt, Instant consumedAt, Instant revokedAt) {
        boolean activeAt(Instant now) {
            return now.isBefore(expiresAt) && consumedAt == null && revokedAt == null;
        }
    }
}
