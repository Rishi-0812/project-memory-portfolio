package com.projectmemory.documents;

import com.projectmemory.auth.AuthenticatedUser;
import com.projectmemory.projects.ProjectAudit;
import com.projectmemory.projects.ProjectProblem;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice(assignableTypes = DocumentController.class)
class DocumentExceptionHandler {
    private final ObjectProvider<ProjectAudit> audit;

    DocumentExceptionHandler(ObjectProvider<ProjectAudit> audit) { this.audit = audit; }

    @ExceptionHandler(DocumentProblem.class)
    ResponseEntity<ErrorBody> document(DocumentProblem problem) {
        denied(problem.projectId(), problem.action());
        return ResponseEntity.status(problem.status()).cacheControl(CacheControl.noStore())
                .body(new ErrorBody(problem.code(), problem.getMessage()));
    }

    @ExceptionHandler(ProjectProblem.class)
    ResponseEntity<ErrorBody> project(ProjectProblem problem) {
        denied(problem.projectId(), problem.action());
        var response = ResponseEntity.status(problem.status()).cacheControl(CacheControl.noStore());
        if (problem.status() == HttpStatus.TOO_MANY_REQUESTS) {
            response.header("Retry-After", "document_retry_cooldown".equals(problem.code()) ? "300" : "3600");
        }
        return response.body(new ErrorBody(problem.code(), problem.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorBody> tooLarge(MaxUploadSizeExceededException ignored) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).cacheControl(CacheControl.noStore())
                .body(new ErrorBody("document_too_large", "The PDF exceeds the configured upload limit."));
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> invalid(Exception ignored) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new ErrorBody("invalid_document_request", "Check the document request and try again."));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<ErrorBody> unavailable(DataAccessException ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                .body(new ErrorBody("document_unavailable", "Document service is temporarily unavailable."));
    }

    private void denied(java.util.UUID projectId, String action) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        Object principal = authentication == null ? null : authentication.getPrincipal();
        ProjectAudit recorder = audit.getIfAvailable();
        if (recorder != null && principal instanceof AuthenticatedUser user) {
            recorder.denied(user.id(), projectId, action);
        }
    }

    record ErrorBody(String code, String message) { }
}
