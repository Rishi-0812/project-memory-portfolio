package com.projectmemory.decisions;

import java.util.List;
import java.util.UUID;

import com.projectmemory.projects.ProjectAuthorization;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DecisionService {
    private final ProjectAuthorization projects;
    private final DecisionRepository repository;
    private final DecisionJobRepository jobs;
    private final DecisionExtractionProvider extractor;

    DecisionService(ProjectAuthorization projects, DecisionRepository repository,
            DecisionJobRepository jobs, DecisionExtractionProvider extractor) {
        this.projects = projects;
        this.repository = repository;
        this.jobs = jobs;
        this.extractor = extractor;
    }

    @Transactional
    public DecisionDtos.Scan requestScan(UUID actor, UUID projectId, UUID documentId) {
        projects.requireDecisionScan(actor, projectId);
        DecisionRepository.Source source = repository.readySource(projectId, documentId, true)
                .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "document_not_ready",
                        "An active, processed document is required.", projectId, "DECISION_SCAN"));
        if (source.chunkCount() == 0) throw problem(HttpStatus.CONFLICT, "document_has_no_text",
                "This document has no text to scan.", projectId, "DECISION_SCAN");
        UUID id = repository.enqueue(actor, projectId, documentId, source, extractor.profile());
        return repository.scan(projectId, id).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<DecisionDtos.Scan> scans(UUID actor, UUID projectId) {
        projects.requireRead(actor, projectId, "DECISION_SCAN_LIST");
        return repository.scans(projectId);
    }

    @Transactional(readOnly = true)
    public DecisionDtos.Scan scan(UUID actor, UUID projectId, UUID jobId) {
        projects.requireRead(actor, projectId, "DECISION_SCAN_READ");
        return repository.scan(projectId, jobId).orElseThrow(() -> problem(HttpStatus.NOT_FOUND,
                "decision_scan_not_found", "Decision scan not found.", projectId, "DECISION_SCAN_READ"));
    }

    @Transactional
    public DecisionDtos.Scan retry(UUID actor, UUID projectId, UUID jobId) {
        projects.requireDecisionWrite(actor, projectId, "DECISION_SCAN_RETRY", false);
        String outcome = jobs.retry(jobId);
        switch (outcome) {
            case "QUEUED" -> { }
            case "COOLDOWN" -> throw problem(HttpStatus.TOO_MANY_REQUESTS,
                    "decision_retry_cooldown", "Wait before retrying.", projectId, "DECISION_SCAN_RETRY");
            case "LIMIT" -> throw problem(HttpStatus.CONFLICT,
                    "decision_retry_limit", "The retry limit was reached.", projectId, "DECISION_SCAN_RETRY");
            case "NOT_FAILED" -> throw problem(HttpStatus.CONFLICT,
                    "decision_scan_not_failed", "Only failed scans can be retried.", projectId, "DECISION_SCAN_RETRY");
            default -> throw problem(HttpStatus.NOT_FOUND,
                    "decision_scan_not_found", "Decision scan not found.", projectId, "DECISION_SCAN_RETRY");
        }
        projects.audit(actor, projectId, "DECISION_SCAN_RETRY", jobId);
        return repository.scan(projectId, jobId).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<DecisionDtos.Suggestion> suggestions(UUID actor, UUID projectId) {
        projects.requireRead(actor, projectId, "DECISION_SUGGESTIONS_READ");
        return repository.suggestions(projectId);
    }

    @Transactional(readOnly = true)
    public List<DecisionDtos.Decision> decisions(UUID actor, UUID projectId) {
        projects.requireRead(actor, projectId, "DECISIONS_READ");
        return repository.decisions(projectId);
    }

    @Transactional
    public UUID approve(UUID actor, UUID projectId, UUID suggestionId, DecisionDtos.Review request) {
        projects.requireDecisionWrite(actor, projectId, "DECISION_APPROVE", true);
        requireSuggestionExistsAndPending(projectId, suggestionId, "DECISION_APPROVE");
        DecisionRepository.SuggestionRow suggestion = repository.lockSuggestion(projectId, suggestionId)
                .orElseThrow(() -> conflict(projectId, "DECISION_APPROVE"));
        requirePending(suggestion, request, projectId, "DECISION_APPROVE");
        String title = request.title() == null ? suggestion.title() : request.title();
        String statement = request.statement() == null ? suggestion.statement() : request.statement();
        validateText(title, statement, projectId, "DECISION_APPROVE");
        List<DecisionDtos.Evidence> evidence = repository.evidence("suggestion_id", suggestionId);
        if (evidence.isEmpty() || evidence.stream().anyMatch(item -> !"AVAILABLE".equals(item.sourceState())
                || !repository.visibleEvidence(projectId, item))) {
            throw problem(HttpStatus.CONFLICT, "decision_evidence_changed",
                    "The source changed. Scan again.", projectId, "DECISION_APPROVE");
        }
        UUID old = request.supersedesId();
        if (old != null) requireActive(projectId, old, "DECISION_APPROVE");
        UUID decisionId = UUID.randomUUID();
        repository.insertDecision(decisionId, projectId, title.strip(), statement.strip(),
                "SUGGESTION", suggestionId, actor, old);
        repository.copyEvidence(projectId, suggestionId, decisionId);
        if (old != null && !repository.supersede(projectId, old)) throw conflict(projectId, "DECISION_APPROVE");
        if (!repository.review(suggestionId, actor, suggestion.version(), "APPROVED",
                title.strip(), statement.strip(), null)) throw conflict(projectId, "DECISION_APPROVE");
        projects.audit(actor, projectId, old == null ? "DECISION_APPROVED" : "DECISION_SUPERSEDED", decisionId);
        return decisionId;
    }

    @Transactional
    public void reject(UUID actor, UUID projectId, UUID suggestionId, DecisionDtos.Review request) {
        projects.requireDecisionWrite(actor, projectId, "DECISION_REJECT", false);
        requireSuggestionExistsAndPending(projectId, suggestionId, "DECISION_REJECT");
        DecisionRepository.SuggestionRow suggestion = repository.lockSuggestion(projectId, suggestionId)
                .orElseThrow(() -> conflict(projectId, "DECISION_REJECT"));
        requirePending(suggestion, request, projectId, "DECISION_REJECT");
        String reason = request.reason();
        if (reason != null && reason.length() > 500) throw problem(HttpStatus.BAD_REQUEST,
                "invalid_decision", "Review reason is too long.", projectId, "DECISION_REJECT");
        if (!repository.review(suggestionId, actor, suggestion.version(), "REJECTED",
                null, null, reason == null ? null : reason.strip())) throw conflict(projectId, "DECISION_REJECT");
        projects.audit(actor, projectId, "DECISION_REJECTED", suggestionId);
    }

    @Transactional
    public UUID manual(UUID actor, UUID projectId, DecisionDtos.Create request) {
        projects.requireDecisionWrite(actor, projectId, "DECISION_MANUAL", false);
        if (request == null) throw problem(HttpStatus.BAD_REQUEST, "invalid_decision",
                "Enter a decision.", projectId, "DECISION_MANUAL");
        validateText(request.title(), request.statement(), projectId, "DECISION_MANUAL");
        List<DecisionDtos.EvidenceInput> evidence = validatedEvidence(projectId, request.evidence(), "DECISION_MANUAL");
        UUID id = UUID.randomUUID();
        repository.insertDecision(id, projectId, request.title().strip(), request.statement().strip(),
                "MANUAL", null, actor, null);
        evidence.forEach(item -> repository.addEvidence(projectId, id, item));
        projects.audit(actor, projectId, "DECISION_MANUAL", id);
        return id;
    }

    @Transactional
    public UUID supersede(UUID actor, UUID projectId, UUID oldId, DecisionDtos.Supersede request) {
        projects.requireDecisionWrite(actor, projectId, "DECISION_SUPERSEDE", true);
        if (request == null) throw problem(HttpStatus.BAD_REQUEST, "invalid_decision",
                "Enter a replacement decision.", projectId, "DECISION_SUPERSEDE");
        validateText(request.title(), request.statement(), projectId, "DECISION_SUPERSEDE");
        requireActive(projectId, oldId, "DECISION_SUPERSEDE");
        List<DecisionDtos.EvidenceInput> evidence = validatedEvidence(projectId, request.evidence(),
                "DECISION_SUPERSEDE");
        UUID id = UUID.randomUUID();
        repository.insertDecision(id, projectId, request.title().strip(), request.statement().strip(),
                "MANUAL", null, actor, oldId);
        evidence.forEach(item -> repository.addEvidence(projectId, id, item));
        if (!repository.supersede(projectId, oldId)) throw conflict(projectId, "DECISION_SUPERSEDE");
        projects.audit(actor, projectId, "DECISION_SUPERSEDED", id);
        return id;
    }

    private void requireActive(UUID projectId, UUID oldId, String action) {
        String visible = repository.decisionStatus(projectId, oldId).orElseThrow(() -> problem(
                HttpStatus.NOT_FOUND, "decision_not_found", "Decision not found.", projectId, action));
        if (!"ACTIVE".equals(visible)) throw problem(HttpStatus.CONFLICT, "decision_already_superseded",
                "This decision already has a replacement.", projectId, action);
        String locked = repository.lockDecisionStatus(projectId, oldId)
                .orElseThrow(() -> conflict(projectId, action));
        if (!"ACTIVE".equals(locked)) throw conflict(projectId, action);
    }

    private void requireSuggestionExistsAndPending(UUID projectId, UUID id, String action) {
        String status = repository.suggestionStatus(projectId, id).orElseThrow(() -> problem(
                HttpStatus.NOT_FOUND, "suggestion_not_found", "Suggestion not found.", projectId, action));
        if (!"PENDING".equals(status)) throw conflict(projectId, action);
    }

    private List<DecisionDtos.EvidenceInput> validatedEvidence(UUID projectId,
            List<DecisionDtos.EvidenceInput> supplied, String action) {
        List<DecisionDtos.EvidenceInput> items = supplied == null ? List.of() : supplied;
        if (items.size() > 5) throw problem(HttpStatus.BAD_REQUEST, "invalid_decision",
                "Too many evidence links.", projectId, action);
        for (var item : items) {
            if (item == null || item.documentId() == null || item.chunkId() == null
                    || item.pageNumber() == null || item.pageNumber() < 1 || item.quote() == null
                    || item.quote().length() < 8 || item.quote().length() > 300
                    || !repository.visibleEvidence(projectId, new DecisionDtos.Evidence(item.documentId(),
                            item.chunkId(), item.pageNumber(), item.quote(), "AVAILABLE"))) {
                throw problem(HttpStatus.BAD_REQUEST, "invalid_decision_evidence",
                        "Choose current evidence from this project.", projectId, action);
            }
        }
        return items;
    }

    private void requirePending(DecisionRepository.SuggestionRow suggestion,
            DecisionDtos.Review request, UUID projectId, String action) {
        if (!"PENDING".equals(suggestion.status()) || request == null || request.version() == null
                || request.version() != suggestion.version()) throw conflict(projectId, action);
    }

    private void validateText(String title, String statement, UUID projectId, String action) {
        if (title == null || statement == null || title.strip().length() < 3
                || title.strip().length() > 160 || statement.strip().length() < 10
                || statement.strip().length() > 1200
                || title.codePoints().anyMatch(Character::isISOControl)
                || statement.codePoints().anyMatch(Character::isISOControl)) {
            throw problem(HttpStatus.BAD_REQUEST, "invalid_decision",
                    "Enter a title and decision statement within the limits.", projectId, action);
        }
    }

    private DecisionProblem conflict(UUID projectId, String action) {
        return problem(HttpStatus.CONFLICT, "decision_changed",
                "This decision changed. Refresh and try again.", projectId, action);
    }

    private DecisionProblem problem(HttpStatus status, String code, String message,
            UUID projectId, String action) {
        return new DecisionProblem(status, code, message, projectId, action);
    }
}
