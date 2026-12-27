package com.projectmemory.projects;

import java.util.UUID;

import org.springframework.http.HttpStatus;

public class ProjectProblem extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final UUID projectId;
    private final String action;

    public ProjectProblem(HttpStatus status, String code, String message, UUID projectId, String action) {
        super(message);
        this.status = status;
        this.code = code;
        this.projectId = projectId;
        this.action = action;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public UUID projectId() { return projectId; }
    public String action() { return action; }
}
