package com.projectmemory.search;

import java.util.UUID;

import com.projectmemory.projects.ProjectAuthorization;
import com.projectmemory.projects.ProjectProblem;
import com.projectmemory.projects.ProjectRole;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SearchAccess {
    private final ProjectAuthorization projects;
    private final EmbeddingJobRepository jobs;

    SearchAccess(ProjectAuthorization projects, EmbeddingJobRepository jobs) {
        this.projects = projects;
        this.jobs = jobs;
    }

    @Transactional
    public void beforeEmbedding(UUID actor, UUID projectId) {
        projects.requireSearch(actor, projectId);
    }

    @Transactional
    public void beforeAsk(UUID actor, UUID projectId) {
        projects.requireAsk(actor, projectId);
    }

    @Transactional
    public void retry(UUID actor, UUID projectId, UUID documentId) {
        ProjectRole role = projects.requireRead(actor, projectId, "EMBEDDING_RETRY");
        if (role == ProjectRole.VIEWER) throw new ProjectProblem(HttpStatus.FORBIDDEN,
                "embedding_retry_forbidden", "You cannot retry embeddings.", projectId, "EMBEDDING_RETRY");
        String outcome = jobs.retry(documentId);
        switch (outcome) {
            case "QUEUED" -> { }
            case "COOLDOWN" -> throw new ProjectProblem(HttpStatus.TOO_MANY_REQUESTS,
                    "embedding_retry_cooldown", "Wait before retrying embeddings.", projectId, "EMBEDDING_RETRY");
            case "LIMIT" -> throw new ProjectProblem(HttpStatus.CONFLICT,
                    "embedding_retry_limit", "The embedding retry limit was reached.", projectId, "EMBEDDING_RETRY");
            case "NOT_FAILED" -> throw new ProjectProblem(HttpStatus.CONFLICT,
                    "embeddings_not_failed", "Only failed embeddings can be retried.", projectId, "EMBEDDING_RETRY");
            default -> throw new ProjectProblem(HttpStatus.NOT_FOUND,
                    "document_not_found", "Document not found.", projectId, "EMBEDDING_RETRY");
        }
        projects.audit(actor, projectId, "EMBEDDING_RETRY", documentId);
    }
}
