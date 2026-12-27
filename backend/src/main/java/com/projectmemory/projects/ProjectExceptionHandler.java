package com.projectmemory.projects;

import com.projectmemory.auth.AuthenticatedUser;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = ProjectController.class)
class ProjectExceptionHandler {
    private final ObjectProvider<ProjectAudit> audit;

    ProjectExceptionHandler(ObjectProvider<ProjectAudit> audit) { this.audit = audit; }

    @ExceptionHandler(ProjectProblem.class)
    ResponseEntity<ErrorBody> problem(ProjectProblem problem) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        Object principal = authentication == null ? null : authentication.getPrincipal();
        ProjectAudit recorder = audit.getIfAvailable();
        if (recorder != null && principal instanceof AuthenticatedUser user) {
            recorder.denied(user.id(), problem.projectId(), problem.action());
        }
        var response = ResponseEntity.status(problem.status()).cacheControl(CacheControl.noStore());
        if (problem.status() == HttpStatus.TOO_MANY_REQUESTS) response.header("Retry-After", "3600");
        return response.body(new ErrorBody(problem.code(), problem.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            IllegalArgumentException.class})
    ResponseEntity<ErrorBody> invalid(Exception ignored) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new ErrorBody("invalid_project_request", "Check the project details and try again."));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ErrorBody> unavailable(DataAccessException ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                .body(new ErrorBody("project_unavailable", "Project service is temporarily unavailable."));
    }

    record ErrorBody(String code, String message) { }
}
