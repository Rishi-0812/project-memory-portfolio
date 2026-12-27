package com.projectmemory.search;

import java.util.List;
import java.util.UUID;

import com.projectmemory.projects.ProjectAuthorization;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class SearchRepository {
    private final JdbcTemplate jdbc;
    private final ProjectAuthorization projects;
    private final EmbeddingSettings settings;

    SearchRepository(JdbcTemplate jdbc, ProjectAuthorization projects, EmbeddingSettings settings) {
        this.jdbc = jdbc;
        this.projects = projects;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public SearchResponse search(UUID actor, UUID projectId, EmbeddingProvider.EmbeddingBatch query, int limit) {
        projects.requireRead(actor, projectId, "SEMANTIC_SEARCH");
        List<Profile> profiles = jdbc.query("SELECT model_name, model_digest FROM project_memory.embedding_profiles "
                + "WHERE id = ? AND active", (rs, row) -> new Profile(
                rs.getString("model_name"), rs.getString("model_digest")), settings.profileId());
        if (profiles.size() != 1 || !settings.model().equals(profiles.getFirst().name())) {
            throw new SearchProblem(HttpStatus.SERVICE_UNAVAILABLE, "search_unavailable",
                    "Search is temporarily unavailable.");
        }
        int[] counts = jdbc.queryForObject("SELECT "
                + "count(*) FILTER (WHERE j.status = 'READY') AS ready, "
                + "count(*) FILTER (WHERE j.status IN ('PENDING','PROCESSING')) AS pending, "
                + "count(*) FILTER (WHERE j.status = 'FAILED') AS failed "
                + "FROM project_memory.documents d "
                + "JOIN project_memory.document_processing_jobs p ON p.document_id = d.id "
                + "LEFT JOIN project_memory.document_embedding_jobs j "
                + "ON j.document_id = d.id AND j.profile_id = ? "
                + "WHERE d.project_id = ? AND d.status = 'ACTIVE' AND p.status = 'READY'",
                (rs, row) -> new int[] { rs.getInt("ready"), rs.getInt("pending"), rs.getInt("failed") },
                settings.profileId(), projectId);
        if (counts == null) throw new SearchProblem(HttpStatus.SERVICE_UNAVAILABLE,
                "search_unavailable", "Search is temporarily unavailable.");
        if (profiles.getFirst().digest() == null) {
            return new SearchResponse(counts[1] > 0 ? "INDEXING" : counts[2] > 0 ? "FAILED" : "NO_DOCUMENTS",
                    List.of(), counts[0], counts[1], counts[2]);
        }
        if (!profiles.getFirst().digest().equals(query.digest())) {
            throw new SearchProblem(HttpStatus.SERVICE_UNAVAILABLE, "embedding_model_mismatch",
                    "The search model changed. Search is temporarily unavailable.");
        }
        String sql = "WITH eligible AS MATERIALIZED ("
                + "SELECT e.chunk_id, e.document_id, c.ordinal, c.page_number, c.content, "
                + "d.original_filename, e.embedding OPERATOR(project_memory.<=>) "
                + "?::project_memory.vector AS distance "
                + "FROM project_memory.chunk_embeddings e "
                + "JOIN project_memory.document_chunks c ON c.id = e.chunk_id "
                + "JOIN project_memory.documents d ON d.id = e.document_id AND d.project_id = e.project_id "
                + "JOIN project_memory.document_processing_jobs p ON p.document_id = d.id "
                + "JOIN project_memory.document_embedding_jobs j "
                + "ON j.document_id = d.id AND j.profile_id = e.profile_id "
                + "WHERE e.project_id = ? AND e.profile_id = ? AND d.status = 'ACTIVE' "
                + "AND p.status = 'READY' AND j.status = 'READY') "
                + "SELECT * FROM eligible ORDER BY distance, document_id, ordinal LIMIT ?";
        List<SearchResponse.Hit> hits = jdbc.query(sql, (rs, row) -> {
            UUID documentId = (UUID) rs.getObject("document_id");
            UUID chunkId = (UUID) rs.getObject("chunk_id");
            int page = rs.getInt("page_number");
            return new SearchResponse.Hit(documentId, rs.getString("original_filename"), page,
                    chunkId, rs.getString("content"), 1.0 - rs.getDouble("distance"),
                    "document:" + documentId + ":page:" + page + ":chunk:" + chunkId);
        }, EmbeddingJobRepository.literal(query.vectors().getFirst()), projectId, settings.profileId(), limit);
        String state = counts[0] > 0 ? "READY" : counts[1] > 0 ? "INDEXING"
                : counts[2] > 0 ? "FAILED" : "NO_DOCUMENTS";
        return new SearchResponse(state, hits, counts[0], counts[1], counts[2]);
    }

    @Transactional(readOnly = true)
    public void requireVisibleEvidence(UUID actor, UUID projectId, List<SearchResponse.Hit> hits) {
        projects.requireRead(actor, projectId, "ASK_PROJECT");
        String sql = "SELECT count(*) FROM project_memory.document_chunks c "
                + "JOIN project_memory.documents d ON d.id = c.document_id AND d.project_id = c.project_id "
                + "JOIN project_memory.document_processing_jobs p ON p.document_id = d.id "
                + "JOIN project_memory.document_embedding_jobs j ON j.document_id = d.id "
                + "JOIN project_memory.chunk_embeddings e ON e.chunk_id = c.id "
                + "AND e.document_id = d.id AND e.project_id = d.project_id AND e.profile_id = j.profile_id "
                + "JOIN project_memory.embedding_profiles m ON m.id = e.profile_id "
                + "WHERE c.id = ? AND c.document_id = ? AND c.project_id = ? AND c.page_number = ? "
                + "AND c.content = ? AND d.original_filename = ? "
                + "AND d.status = 'ACTIVE' AND p.status = 'READY' AND j.status = 'READY' "
                + "AND m.id = ? AND m.active";
        for (SearchResponse.Hit hit : hits) {
            Integer visible = jdbc.queryForObject(sql, Integer.class, hit.chunkId(), hit.documentId(),
                    projectId, hit.pageNumber(), hit.snippet(), hit.filename(), settings.profileId());
            if (visible == null || visible != 1) {
                throw new SearchProblem(HttpStatus.CONFLICT, "evidence_changed",
                        "The project evidence changed. Ask again.");
            }
        }
    }

    private record Profile(String name, String digest) { }
}
