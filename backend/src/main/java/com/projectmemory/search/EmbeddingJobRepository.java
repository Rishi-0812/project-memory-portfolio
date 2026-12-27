package com.projectmemory.search;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

@Repository
class EmbeddingJobRepository {
    private final JdbcTemplate worker;
    private final JdbcTemplate web;
    private final JsonMapper json = JsonMapper.builder().build();

    EmbeddingJobRepository(JdbcTemplate web, @Value("${spring.datasource.url}") String url,
            @Value("${project-memory.database.worker-password}") String password) {
        this.web = web;
        this.worker = new JdbcTemplate(new DriverManagerDataSource(url, "project_memory_worker", password));
    }

    Optional<Claim> claim() {
        return worker.query("SELECT * FROM project_memory.claim_embedding_job()",
                (rs, row) -> new Claim((UUID) rs.getObject("document_id"),
                        (UUID) rs.getObject("project_id"), rs.getString("profile_id"),
                        (UUID) rs.getObject("lease_token"))).stream().findFirst();
    }

    boolean renew(Claim claim) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.renew_embedding_job(?, ?, ?)", Boolean.class,
                claim.documentId(), claim.profileId(), claim.leaseToken()));
    }

    List<Chunk> chunks(Claim claim, int afterOrdinal) {
        return worker.query("SELECT * FROM project_memory.embedding_job_chunks(?, ?, ?, ?, 8)",
                (rs, row) -> new Chunk((UUID) rs.getObject("chunk_id"),
                        rs.getInt("ordinal"), rs.getString("content")),
                claim.documentId(), claim.profileId(), claim.leaseToken(), afterOrdinal);
    }

    boolean bindDigest(Claim claim, String digest) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.bind_embedding_digest(?, ?, ?, ?)", Boolean.class,
                claim.documentId(), claim.profileId(), claim.leaseToken(), digest));
    }

    boolean write(Claim claim, List<Chunk> chunks, List<float[]> vectors) {
        List<Map<String, String>> items = new java.util.ArrayList<>();
        for (int index = 0; index < chunks.size(); index++) {
            items.add(Map.of("chunkId", chunks.get(index).id().toString(),
                    "embedding", literal(vectors.get(index))));
        }
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.write_embedding_batch(?, ?, ?, ?::jsonb)", Boolean.class,
                claim.documentId(), claim.profileId(), claim.leaseToken(), json.writeValueAsString(items)));
    }

    boolean complete(Claim claim) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.complete_embedding_job(?, ?, ?)", Boolean.class,
                claim.documentId(), claim.profileId(), claim.leaseToken()));
    }

    boolean fail(Claim claim, EmbeddingFailure failure) {
        return Boolean.TRUE.equals(worker.queryForObject(
                "SELECT project_memory.fail_embedding_job(?, ?, ?, ?, ?)", Boolean.class,
                claim.documentId(), claim.profileId(), claim.leaseToken(), failure.code(), failure.retryable()));
    }

    String retry(UUID documentId) {
        return web.queryForObject("SELECT project_memory.retry_embedding_job(?)", String.class, documentId);
    }

    static String literal(float[] vector) {
        StringBuilder result = new StringBuilder("[");
        for (int index = 0; index < vector.length; index++) {
            if (index > 0) result.append(',');
            result.append(Float.toString(vector[index]));
        }
        return result.append(']').toString();
    }

    record Claim(UUID documentId, UUID projectId, String profileId, UUID leaseToken) { }
    record Chunk(UUID id, int ordinal, String content) { }
}
