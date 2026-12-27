package com.projectmemory.documents;

import java.util.UUID;
import org.springframework.http.HttpStatus;

final class DocumentProblem extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final UUID projectId;
    private final String action;

    DocumentProblem(HttpStatus status, String code, String message, UUID projectId, String action) {
        super(message);
        this.status = status;
        this.code = code;
        this.projectId = projectId;
        this.action = action;
    }

    HttpStatus status() { return status; }
    String code() { return code; }
    UUID projectId() { return projectId; }
    String action() { return action; }
}
