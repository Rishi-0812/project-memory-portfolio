package com.projectmemory.decisions;

import com.projectmemory.auth.AuthenticatedUser;
import com.projectmemory.projects.ProjectAudit;
import com.projectmemory.projects.ProjectProblem;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = DecisionController.class)
class DecisionExceptionHandler {
    private final ObjectProvider<ProjectAudit> audits;

    DecisionExceptionHandler(ObjectProvider<ProjectAudit> audits) { this.audits = audits; }

    @ExceptionHandler({DecisionProblem.class, ProjectProblem.class})
    ResponseEntity<ErrorBody> problem(RuntimeException problem) {
        HttpStatus status;
        String code;
        String message;
        java.util.UUID projectId;
        String action;
        if (problem instanceof DecisionProblem decision) {
            status = decision.status(); code = decision.code(); message = decision.getMessage();
            projectId = decision.projectId(); action = decision.action();
        } else {
            ProjectProblem project = (ProjectProblem) problem;
            status = project.status(); code = project.code(); message = project.getMessage();
            projectId = project.projectId(); action = project.action();
        }
        Object principal = SecurityContextHolder.getContext().getAuthentication() == null ? null
                : SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        ProjectAudit audit = audits.getIfAvailable();
        if (audit != null && principal instanceof AuthenticatedUser user
                && status != HttpStatus.TOO_MANY_REQUESTS) {
            audit.denied(user.id(), projectId, action);
        }
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        // The scan limit is a rolling hour, so it has no fixed retry delay.
        if ("decision_retry_cooldown".equals(code)) response.header("Retry-After", "300");
        return response.body(new ErrorBody(code, message));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class})
    ResponseEntity<ErrorBody> invalid(Exception ignored) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new ErrorBody("invalid_decision_request", "Check the decision details and try again."));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorBody> conflict(DataIntegrityViolationException ignored) {
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore())
                .body(new ErrorBody("decision_changed", "Refresh the decisions and try again."));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ErrorBody> unavailable(DataAccessException ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                .body(new ErrorBody("decision_unavailable", "Decisions are temporarily unavailable."));
    }

    record ErrorBody(String code, String message) { }
}
