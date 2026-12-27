package com.projectmemory.search;

import jakarta.servlet.http.HttpServletRequest;
import com.projectmemory.auth.AuthenticatedUser;
import com.projectmemory.projects.ProjectAudit;
import com.projectmemory.projects.ProjectProblem;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = {SearchController.class, AskController.class})
class SearchExceptionHandler {
    private final ObjectProvider<ProjectAudit> audit;

    SearchExceptionHandler(ObjectProvider<ProjectAudit> audit) { this.audit = audit; }

    @ExceptionHandler(SearchProblem.class)
    ResponseEntity<ErrorBody> search(SearchProblem problem) {
        return ResponseEntity.status(problem.status()).cacheControl(CacheControl.noStore())
                .body(new ErrorBody(problem.code(), problem.getMessage()));
    }

    @ExceptionHandler(ProjectProblem.class)
    ResponseEntity<ErrorBody> project(ProjectProblem problem) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        Object principal = authentication == null ? null : authentication.getPrincipal();
        ProjectAudit recorder = audit.getIfAvailable();
        if (recorder != null && principal instanceof AuthenticatedUser user) {
            recorder.denied(user.id(), problem.projectId(), problem.action());
        }
        var response = ResponseEntity.status(problem.status()).cacheControl(CacheControl.noStore());
        if (problem.status() == HttpStatus.TOO_MANY_REQUESTS) {
            response.header("Retry-After", ("search_rate_limited".equals(problem.code())
                    || "ask_rate_limited".equals(problem.code())) ? "600" : "300");
        }
        return response.body(new ErrorBody(problem.code(), problem.getMessage()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> invalid(Exception ignored, HttpServletRequest request) {
        boolean ask = request.getRequestURI().endsWith("/ask");
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new ErrorBody(ask ? "invalid_ask_request" : "invalid_search_request",
                        ask ? "Check the question and try again." : "Check the search request and try again."));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ErrorBody> unavailable(DataAccessException ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                .body(new ErrorBody("search_unavailable", "Search is temporarily unavailable."));
    }

    record ErrorBody(String code, String message) { }
}
