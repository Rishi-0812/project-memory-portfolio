package com.projectmemory.decisions;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

@Repository
class DecisionJobRepository {
    private final JdbcTemplate worker;
    private final JdbcTemplate web;
    private final JsonMapper json = JsonMapper.builder().build();

    DecisionJobRepository(JdbcTemplate web, @Value("${spring.datasource.url}") String url,
            @Value("${project-memory.database.worker-password}") String password) {
        this.web = web;
        this.worker = new JdbcTemplate(new DriverManagerDataSource(url, "project_memory_worker", password));
    }

    String retry(UUID id) {
        return web.queryForObject("SELECT project_memory.retry_decision_job(?)", String.class, id);
    }

    Optional<Claim> claim() {
        return worker.query("SELECT * FROM project_memory.claim_decision_job()",
                (rs, n) -> new Claim((UUID) rs.getObject("job_id"),
                        (UUID) rs.getObject("project_id"), (UUID) rs.getObject("document_id"),
                        (UUID) rs.getObject("lease_token"))).stream().findFirst();
    }

    boolean renew(Claim claim) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.renew_decision_job(?,?)", Boolean.class,
                claim.jobId(), claim.token()));
    }

    List<Chunk> chunks(Claim claim, int afterOrdinal, int maxRows) {
        return worker.query("SELECT * FROM project_memory.decision_job_chunks(?,?,?,?)",
                (rs, n) -> new Chunk((UUID) rs.getObject("chunk_id"), rs.getInt("ordinal"),
                        rs.getInt("page_number"), rs.getString("content")),
                claim.jobId(), claim.token(), afterOrdinal, maxRows);
    }

    boolean complete(Claim claim, List<DecisionCandidate> candidates) {
        String payload = json.writeValueAsString(candidates);
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.complete_decision_job(?,?,?::jsonb)", Boolean.class,
                claim.jobId(), claim.token(), payload));
    }

    boolean fail(Claim claim, String code, boolean retryable) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.fail_decision_job(?,?,?,?)", Boolean.class,
                claim.jobId(), claim.token(), code, retryable));
    }

    record Claim(UUID jobId, UUID projectId, UUID documentId, UUID token) { }
    record Chunk(UUID id, int ordinal, int pageNumber, String content) { }
}
