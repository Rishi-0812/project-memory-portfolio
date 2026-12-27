package com.projectmemory.documents;

import java.util.UUID;

import com.projectmemory.projects.ProjectAuthorization;
import com.projectmemory.projects.ProjectProblem;
import com.projectmemory.projects.ProjectRole;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DocumentProcessingService {
    private final DocumentRepository documents;
    private final DocumentProcessingRepository jobs;
    private final ProjectAuthorization projects;

    DocumentProcessingService(DocumentRepository documents, DocumentProcessingRepository jobs,
            ProjectAuthorization projects) {
        this.documents = documents;
        this.jobs = jobs;
        this.projects = projects;
    }

    @Transactional
    DocumentView retry(UUID actor, UUID projectId, UUID documentId) {
        ProjectRole role = projects.requireRead(actor, projectId, "DOCUMENT_PROCESS_RETRY");
        DocumentView current = documents.active(projectId, documentId)
                .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "document_not_found",
                        "Document not found.", projectId)).view();
        if (role == ProjectRole.VIEWER) throw problem(HttpStatus.FORBIDDEN,
                "document_retry_forbidden", "You cannot retry processing.", projectId);
        String outcome = jobs.retry(documentId);
        switch (outcome) {
            case "QUEUED" -> { }
            case "COOLDOWN" -> throw problem(HttpStatus.TOO_MANY_REQUESTS,
                    "document_retry_cooldown", "Wait before retrying processing.", projectId);
            case "LIMIT" -> throw problem(HttpStatus.CONFLICT,
                    "document_retry_limit_reached", "The manual retry limit has been reached.", projectId);
            case "NOT_FAILED" -> throw problem(HttpStatus.CONFLICT,
                    "document_not_failed", "Only failed processing can be retried.", projectId);
            default -> throw problem(HttpStatus.NOT_FOUND, "document_not_found",
                    "Document not found.", projectId);
        }
        projects.audit(actor, projectId, "DOCUMENT_PROCESS_RETRY", documentId);
        return documents.active(projectId, current.id()).orElseThrow().view();
    }

    private ProjectProblem problem(HttpStatus status, String code, String message, UUID projectId) {
        return new ProjectProblem(status, code, message, projectId, "DOCUMENT_PROCESS_RETRY");
    }
}
