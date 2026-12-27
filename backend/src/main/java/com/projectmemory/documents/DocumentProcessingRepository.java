package com.projectmemory.documents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

@Repository
class DocumentProcessingRepository {
    private final JdbcTemplate worker;
    private final JdbcTemplate web;
    private final JsonMapper json = JsonMapper.builder().build();

    DocumentProcessingRepository(JdbcTemplate web,
            @Value("${spring.datasource.url}") String url,
            @Value("${project-memory.database.worker-password}") String password) {
        this.web = web;
        // This small, separate connection source does not reuse a request-scoped pool connection.
        this.worker = new JdbcTemplate(new DriverManagerDataSource(url, "project_memory_worker", password));
    }

    String retry(UUID documentId) {
        return web.queryForObject("SELECT project_memory.retry_document_processing(?)", String.class, documentId);
    }

    Optional<Claim> claim() {
        worker.queryForObject("SELECT project_memory.expire_document_processing()", Integer.class);
        return worker.query("SELECT * FROM project_memory.claim_document_processing()",
                (rs, row) -> new Claim((UUID) rs.getObject("document_id"),
                        (UUID) rs.getObject("project_id"), rs.getString("storage_key"),
                        (UUID) rs.getObject("lease_token"))).stream().findFirst();
    }

    boolean renew(Claim claim) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.renew_document_processing(?, ?)",
                Boolean.class, claim.documentId(), claim.leaseToken()));
    }

    boolean complete(Claim claim, List<DocumentChunker.Chunk> chunks) {
        String payload = json.writeValueAsString(chunks);
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.complete_document_processing(?, ?, ?::jsonb)",
                Boolean.class, claim.documentId(), claim.leaseToken(), payload));
    }

    boolean fail(Claim claim, ProcessingFailure failure) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.fail_document_processing(?, ?, ?, ?)",
                Boolean.class, claim.documentId(), claim.leaseToken(), failure.code(), failure.retryable()));
    }

    record Claim(UUID documentId, UUID projectId, String storageKey, UUID leaseToken) { }
}
