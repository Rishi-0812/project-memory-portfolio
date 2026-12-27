package com.projectmemory.projects;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Shared service-layer gate for project-scoped modules. Call inside a transaction. */
@Service
public class ProjectAuthorization {
    private final ProjectScope scope;
    private final ProjectRepository projects;
    private final RecentAuthentication recentAuthentication;

    ProjectAuthorization(ProjectScope scope, ProjectRepository projects, RecentAuthentication recentAuthentication) {
        this.scope = scope;
        this.projects = projects;
        this.recentAuthentication = recentAuthentication;
    }

    public ProjectRole requireRead(UUID actor, UUID projectId, String action) {
        scope.activate(actor, projectId);
        return projects.role(projectId, actor).orElseThrow(() -> new ProjectProblem(HttpStatus.NOT_FOUND,
                "project_not_found", "Project or document not found.", projectId, action));
    }

    public void requireUpload(UUID actor, UUID projectId) {
        ProjectRole role = requireRead(actor, projectId, "DOCUMENT_UPLOAD");
        if (role == ProjectRole.VIEWER) throw new ProjectProblem(HttpStatus.FORBIDDEN,
                "document_upload_forbidden", "You cannot upload to this project.", projectId, "DOCUMENT_UPLOAD");
        projects.lockActor(actor);
        if (projects.recentActions("DOCUMENT_UPLOAD", Instant.now().minus(Duration.ofHours(1))) >= 30) {
            throw new ProjectProblem(HttpStatus.TOO_MANY_REQUESTS, "document_rate_limited",
                    "Too many uploads. Try again later.", projectId, "DOCUMENT_UPLOAD");
        }
    }

    public void requireDelete(UUID actor, UUID projectId) {
        if (requireRead(actor, projectId, "DOCUMENT_DELETE") != ProjectRole.OWNER) {
            throw new ProjectProblem(HttpStatus.FORBIDDEN, "document_delete_forbidden",
                    "Only a project owner can delete documents.", projectId, "DOCUMENT_DELETE");
        }
        recentAuthentication.require(projectId, "DOCUMENT_DELETE");
    }

    public void requireSearch(UUID actor, UUID projectId) {
        requireRead(actor, projectId, "SEMANTIC_SEARCH");
        projects.lockActor(actor);
        if (projects.recentActions("SEMANTIC_SEARCH_REQUESTED",
                Instant.now().minus(Duration.ofMinutes(10))) >= 30) {
            throw new ProjectProblem(HttpStatus.TOO_MANY_REQUESTS, "search_rate_limited",
                    "Too many searches. Try again later.", projectId, "SEMANTIC_SEARCH");
        }
        projects.audit(actor, projectId, "SEMANTIC_SEARCH_REQUESTED", null, "SUCCESS");
    }

    public void requireAsk(UUID actor, UUID projectId) {
        requireRead(actor, projectId, "ASK_PROJECT");
        projects.lockActor(actor);
        if (projects.recentActions("ASK_PROJECT_REQUESTED",
                Instant.now().minus(Duration.ofMinutes(10))) >= 10) {
            throw new ProjectProblem(HttpStatus.TOO_MANY_REQUESTS, "ask_rate_limited",
                    "Too many questions. Try again later.", projectId, "ASK_PROJECT");
        }
        projects.audit(actor, projectId, "ASK_PROJECT_REQUESTED", null, "SUCCESS");
    }

    public void requireDecisionWrite(UUID actor, UUID projectId, String action, boolean recent) {
        if (requireRead(actor, projectId, action) == ProjectRole.VIEWER) {
            throw new ProjectProblem(HttpStatus.FORBIDDEN, "decision_forbidden",
                    "You cannot change decisions in this project.", projectId, action);
        }
        if (recent) recentAuthentication.require(projectId, action);
    }

    public void requireDecisionScan(UUID actor, UUID projectId) {
        requireDecisionWrite(actor, projectId, "DECISION_SCAN", false);
        projects.lockActor(actor);
        if (projects.recentActions("DECISION_SCAN_REQUESTED",
                Instant.now().minus(Duration.ofHours(1))) >= 5) {
            throw new ProjectProblem(HttpStatus.TOO_MANY_REQUESTS, "decision_scan_rate_limited",
                    "Too many decision scans. Try again later.", projectId, "DECISION_SCAN");
        }
        projects.audit(actor, projectId, "DECISION_SCAN_REQUESTED", null, "SUCCESS");
    }

    public void audit(UUID actor, UUID projectId, String action, UUID documentId) {
        projects.audit(actor, projectId, action, documentId, "SUCCESS");
    }
}
