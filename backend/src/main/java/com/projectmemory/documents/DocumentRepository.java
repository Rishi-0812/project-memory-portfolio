package com.projectmemory.documents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Repository;

@Repository
class DocumentRepository {
    private final JdbcTemplate jdbc;

    DocumentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    void insert(UUID id, UUID project, String filename, String key, long size, UUID uploader) {
        jdbc.update("INSERT INTO project_memory.documents "
                + "(id, project_id, original_filename, storage_key, size_bytes, uploaded_by) "
                + "VALUES (?, ?, ?, ?, ?, ?)", id, project, filename, key, size, uploader);
        jdbc.update("INSERT INTO project_memory.document_processing_jobs(document_id, project_id) VALUES (?, ?)",
                id, project);
    }

    List<DocumentView> list(UUID project) {
        return jdbc.query("SELECT d.id, d.project_id, d.original_filename, d.content_type, d.size_bytes, "
                + "d.uploaded_by, d.created_at, j.status AS processing_status, j.processed_at, "
                + "(j.status = 'FAILED' AND j.manual_retries < 2 "
                + "AND j.processed_at < CURRENT_TIMESTAMP - INTERVAL '5 minutes') AS retry_eligible "
                + "FROM project_memory.documents d JOIN project_memory.document_processing_jobs j "
                + "ON j.document_id = d.id WHERE d.project_id = ? AND d.status = 'ACTIVE' "
                + "ORDER BY d.created_at DESC, d.id", (rs, row) -> new DocumentView(
                (UUID) rs.getObject("id"), (UUID) rs.getObject("project_id"),
                rs.getString("original_filename"), rs.getString("content_type"), rs.getLong("size_bytes"),
                (UUID) rs.getObject("uploaded_by"), rs.getTimestamp("created_at").toInstant(),
                rs.getString("processing_status"), rs.getTimestamp("processed_at") == null ? null
                        : rs.getTimestamp("processed_at").toInstant(), rs.getBoolean("retry_eligible")), project);
    }

    Optional<StoredDocument> active(UUID project, UUID id) {
        return jdbc.query("SELECT d.id, d.project_id, d.original_filename, d.storage_key, d.content_type, "
                + "d.size_bytes, d.uploaded_by, d.created_at, j.status AS processing_status, j.processed_at, "
                + "(j.status = 'FAILED' AND j.manual_retries < 2 "
                + "AND j.processed_at < CURRENT_TIMESTAMP - INTERVAL '5 minutes') AS retry_eligible "
                + "FROM project_memory.documents d JOIN project_memory.document_processing_jobs j "
                + "ON j.document_id = d.id WHERE d.project_id = ? AND d.id = ? AND d.status = 'ACTIVE'",
                (rs, row) -> new StoredDocument(new DocumentView((UUID) rs.getObject("id"),
                        (UUID) rs.getObject("project_id"), rs.getString("original_filename"),
                        rs.getString("content_type"), rs.getLong("size_bytes"),
                        (UUID) rs.getObject("uploaded_by"), rs.getTimestamp("created_at").toInstant(),
                        rs.getString("processing_status"), rs.getTimestamp("processed_at") == null ? null
                                : rs.getTimestamp("processed_at").toInstant(), rs.getBoolean("retry_eligible")),
                        rs.getString("storage_key")), project, id).stream().findFirst();
    }

    boolean markDeletionPending(UUID project, UUID id) {
        boolean changed = jdbc.update("UPDATE project_memory.documents SET status = 'DELETION_PENDING', "
                + "deletion_requested_at = CURRENT_TIMESTAMP WHERE project_id = ? AND id = ? AND status = 'ACTIVE'",
                project, id) == 1;
        if (changed && !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT project_memory.cancel_document_processing(?)", Boolean.class, id))) {
            throw new DataAccessResourceFailureException("Could not cancel document processing");
        }
        return changed;
    }

    List<PendingPurge> pending(int limit) {
        return jdbc.query("SELECT id, storage_key FROM project_memory.pending_document_purges(?)",
                (rs, row) -> new PendingPurge((UUID) rs.getObject("id"), rs.getString("storage_key")), limit);
    }

    void finishPurge(UUID id) {
        jdbc.queryForObject("SELECT project_memory.finish_document_purge(?)", Boolean.class, id);
    }

    void markPurgeAttempt(UUID id) {
        jdbc.query("SELECT project_memory.mark_document_purge_attempt(?)", rs -> { }, id);
    }

    record StoredDocument(DocumentView view, String key) { }
    record PendingPurge(UUID id, String key) { }
}
