package com.projectmemory.decisions;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class DecisionRepository {
    private final JdbcTemplate jdbc;

    DecisionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    Optional<Source> readySource(UUID projectId, UUID documentId, boolean lock) {
        String sql = "SELECT p.processed_at, count(c.id) AS chunk_count "
                + "FROM project_memory.documents d "
                + "JOIN project_memory.document_processing_jobs p ON p.document_id = d.id "
                + "LEFT JOIN project_memory.document_chunks c ON c.document_id = d.id "
                + "WHERE d.id = ? AND d.project_id = ? AND d.status = 'ACTIVE' AND p.status = 'READY' "
                + "GROUP BY p.processed_at";
        // The document row is locked separately: PostgreSQL cannot FOR UPDATE an aggregate.
        if (lock) jdbc.query("SELECT id FROM project_memory.documents WHERE id = ? AND project_id = ? FOR UPDATE",
                (rs, n) -> (UUID) rs.getObject(1), documentId, projectId);
        return jdbc.query(sql, (rs, n) -> new Source(rs.getTimestamp(1).toInstant(), rs.getInt(2)),
                documentId, projectId).stream().findFirst();
    }

    UUID enqueue(UUID actor, UUID projectId, UUID documentId, Source source, String profile) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO project_memory.decision_detection_jobs "
                + "(id,project_id,document_id,requested_by,source_processed_at,extraction_profile) "
                + "VALUES (?,?,?,?,?,?) ON CONFLICT (document_id,source_processed_at,extraction_profile) DO NOTHING",
                id, projectId, documentId, actor, Timestamp.from(source.processedAt()), profile);
        return jdbc.queryForObject("SELECT id FROM project_memory.decision_detection_jobs "
                + "WHERE document_id=? AND source_processed_at=? AND extraction_profile=?",
                UUID.class, documentId, Timestamp.from(source.processedAt()), profile);
    }

    Optional<DecisionDtos.Scan> scan(UUID projectId, UUID jobId) {
        return jdbc.query("SELECT id,document_id,status,last_error_code,candidate_count,created_at "
                + "FROM project_memory.decision_detection_jobs WHERE project_id=? AND id=?",
                (rs, n) -> new DecisionDtos.Scan((UUID) rs.getObject(1), (UUID) rs.getObject(2),
                        rs.getString(3), rs.getString(4), rs.getInt(5), rs.getTimestamp(6).toInstant()),
                projectId, jobId).stream().findFirst();
    }

    List<DecisionDtos.Scan> scans(UUID projectId) {
        return jdbc.query("SELECT id,document_id,status,last_error_code,candidate_count,created_at "
                + "FROM project_memory.decision_detection_jobs WHERE project_id=? "
                + "ORDER BY created_at DESC LIMIT 50",
                (rs, n) -> new DecisionDtos.Scan((UUID) rs.getObject(1), (UUID) rs.getObject(2),
                        rs.getString(3), rs.getString(4), rs.getInt(5), rs.getTimestamp(6).toInstant()), projectId);
    }

    List<DecisionDtos.Suggestion> suggestions(UUID projectId) {
        return jdbc.query("SELECT id,document_id,title,statement,classification,status,version,created_at "
                + "FROM project_memory.decision_suggestions WHERE project_id=? "
                + "ORDER BY created_at DESC LIMIT 100", (rs, n) -> {
                    UUID id = (UUID) rs.getObject(1);
                    return new DecisionDtos.Suggestion(id, (UUID) rs.getObject(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7),
                            rs.getTimestamp(8).toInstant(), evidence("suggestion_id", id));
                }, projectId);
    }

    Optional<SuggestionRow> lockSuggestion(UUID projectId, UUID id) {
        return jdbc.query("SELECT id,document_id,title,statement,status,version "
                + "FROM project_memory.decision_suggestions WHERE project_id=? AND id=? FOR UPDATE",
                (rs, n) -> new SuggestionRow((UUID) rs.getObject(1), (UUID) rs.getObject(2),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getInt(6)),
                projectId, id).stream().findFirst();
    }

    Optional<String> suggestionStatus(UUID projectId, UUID id) {
        return jdbc.query("SELECT status FROM project_memory.decision_suggestions WHERE project_id=? AND id=?",
                (rs, n) -> rs.getString(1), projectId, id).stream().findFirst();
    }

    boolean review(UUID id, UUID actor, int version, String status, String title,
            String statement, String reason) {
        return jdbc.update("UPDATE project_memory.decision_suggestions SET status=?, "
                + "reviewed_title=?,reviewed_statement=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP, "
                + "rejection_reason=?,version=version+1 WHERE id=? AND status='PENDING' AND version=?",
                status, title, statement, actor, reason, id, version) == 1;
    }

    List<DecisionDtos.Evidence> evidence(String parent, UUID id) {
        if (!"suggestion_id".equals(parent) && !"decision_id".equals(parent))
            throw new IllegalArgumentException("Invalid evidence parent.");
        return jdbc.query("SELECT document_id,chunk_id,page_number,quote,source_state "
                + "FROM project_memory.decision_evidence WHERE " + parent + "=? ORDER BY page_number,id",
                (rs, n) -> new DecisionDtos.Evidence((UUID) rs.getObject(1),
                        (UUID) rs.getObject(2), rs.getInt(3), rs.getString(4), rs.getString(5)), id);
    }

    boolean visibleEvidence(UUID projectId, DecisionDtos.Evidence item) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM project_memory.document_chunks c "
                + "JOIN project_memory.documents d ON d.id=c.document_id "
                + "JOIN project_memory.document_processing_jobs p ON p.document_id=d.id "
                + "WHERE c.id=? AND c.project_id=? AND c.document_id=? AND c.page_number=? "
                + "AND position(? in c.content)>0 AND d.status='ACTIVE' AND p.status='READY'",
                Integer.class, item.chunkId(), projectId, item.documentId(), item.pageNumber(), item.quote());
        return count != null && count == 1;
    }

    List<DecisionDtos.Decision> decisions(UUID projectId) {
        return jdbc.query("SELECT id,title,statement,origin,status,supersedes_id,created_at "
                + "FROM project_memory.decisions WHERE project_id=? ORDER BY created_at DESC LIMIT 100",
                (rs, n) -> {
                    UUID id = (UUID) rs.getObject(1);
                    return new DecisionDtos.Decision(id, rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), (UUID) rs.getObject(6),
                            rs.getTimestamp(7).toInstant(), evidence("decision_id", id));
                }, projectId);
    }

    Optional<String> lockDecisionStatus(UUID projectId, UUID id) {
        return jdbc.query("SELECT status FROM project_memory.decisions WHERE project_id=? AND id=? FOR UPDATE",
                (rs, n) -> rs.getString(1), projectId, id).stream().findFirst();
    }

    Optional<String> decisionStatus(UUID projectId, UUID id) {
        return jdbc.query("SELECT status FROM project_memory.decisions WHERE project_id=? AND id=?",
                (rs, n) -> rs.getString(1), projectId, id).stream().findFirst();
    }

    void insertDecision(UUID id, UUID projectId, String title, String statement,
            String origin, UUID suggestionId, UUID actor, UUID supersedesId) {
        jdbc.update("INSERT INTO project_memory.decisions "
                + "(id,project_id,title,statement,origin,suggestion_id,created_by,supersedes_id) "
                + "VALUES (?,?,?,?,?,?,?,?)", id, projectId, title, statement, origin,
                suggestionId, actor, supersedesId);
    }

    boolean supersede(UUID projectId, UUID oldId) {
        return jdbc.update("UPDATE project_memory.decisions SET status='SUPERSEDED', "
                + "superseded_at=CURRENT_TIMESTAMP WHERE project_id=? AND id=? AND status='ACTIVE'",
                projectId, oldId) == 1;
    }

    void copyEvidence(UUID projectId, UUID suggestionId, UUID decisionId) {
        jdbc.update("INSERT INTO project_memory.decision_evidence "
                + "(id,project_id,decision_id,document_id,chunk_id,page_number,quote,source_state) "
                + "SELECT gen_random_uuid(),project_id,?,document_id,chunk_id,page_number,quote,source_state "
                + "FROM project_memory.decision_evidence WHERE suggestion_id=? AND project_id=?",
                decisionId, suggestionId, projectId);
    }

    void addEvidence(UUID projectId, UUID decisionId, DecisionDtos.EvidenceInput input) {
        jdbc.update("INSERT INTO project_memory.decision_evidence "
                + "(id,project_id,decision_id,document_id,chunk_id,page_number,quote) VALUES (?,?,?,?,?,?,?)",
                UUID.randomUUID(), projectId, decisionId, input.documentId(), input.chunkId(),
                input.pageNumber(), input.quote());
    }

    record Source(java.time.Instant processedAt, int chunkCount) { }
    record SuggestionRow(UUID id, UUID documentId, String title, String statement,
            String status, int version) { }
}
